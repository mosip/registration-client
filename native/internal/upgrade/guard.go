// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package upgrade

import (
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strings"

	"github.com/mosip/registration-client/native/internal/fsops"
)

// java21 is the JRE major version the 1.3.0 client runs on. Every "is this the
// old JRE?" decision compares with "< java21", never "!= 21", so a later JRE
// (22, 25, ...) delivered by a future update is never mistaken for the Java 11
// one. An undetectable JRE (major 0) still counts as old.
const java21 = 21

// java11 is the JRE the pre-1.3.0 application needs. The previous application
// is restored only onto a jre/ that is exactly this major version.
const java11 = 11

// startupVerifiedFile is written by the client (StartupVerifiedMarker) once its
// login screen has loaded. The launcher deletes it whenever it stages a Java 11
// -> 21 migration, so its presence means a 1.3.0+ client has started
// successfully on this installation since the last migration.
const startupVerifiedFile = ".startup-verified"

// ErrAlreadyStarted is returned by Migrate and Rollback when the migrated
// client has already started successfully. Migrating again would empty lib/
// with nothing to refill it; rolling back would put the previous version on a
// database the new version has already changed. Nothing is changed.
var ErrAlreadyStarted = errors.New("the upgraded Registration Client has already started successfully")

// ErrMigrationInputsMissing is returned by Migrate, before anything is changed,
// when a file it needs from .artifacts/ is missing.
var ErrMigrationInputsMissing = errors.New("files needed for the migration are missing")

// isOldJre reports whether a JRE major version is older than Java 21.
func isOldJre(major int) bool {
	return major < java21
}

// StartedVersion returns the version recorded in .startup-verified, and
// whether the marker exists. An unreadable or empty marker still counts as
// present (version "unknown"): both callers are destructive, so they fail
// closed.
func StartedVersion(base string) (string, bool) {
	path := filepath.Join(base, startupVerifiedFile)
	if !fsops.Exists(path) {
		return "", false
	}
	content, err := os.ReadFile(path)
	if err != nil {
		return "unknown", true
	}
	if version := strings.TrimSpace(string(content)); version != "" {
		return version, true
	}
	return "unknown", true
}

// refuseIfStarted returns ErrAlreadyStarted when .startup-verified exists.
func refuseIfStarted(base string) error {
	if version, started := StartedVersion(base); started {
		return fmt.Errorf("%w (version %s, %s)", ErrAlreadyStarted, version, startupVerifiedFile)
	}
	return nil
}

// requireMigrationInputs checks, before Migrate changes anything, that every
// file it copies from .artifacts/ is there. Without this, a run with no
// .artifacts/ (for example a kept copy of migration.exe run after the step 6
// cleanup) emptied lib/ and then failed to copy _launcher.jar back, leaving a
// client that cannot start.
func requireMigrationInputs(paths ...string) error {
	var missing []string
	for _, path := range paths {
		if !fsops.Exists(path) {
			missing = append(missing, filepath.Base(filepath.Dir(path))+"/"+filepath.Base(path))
		}
	}
	if len(missing) > 0 {
		return fmt.Errorf("%w: %s", ErrMigrationInputsMissing, strings.Join(missing, ", "))
	}
	return nil
}
