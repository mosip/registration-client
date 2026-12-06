// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package upgrade

import (
	"bufio"
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"log"
	"os"
	"path/filepath"
	"strings"

	"github.com/mosip/registration-client/native/internal/fsops"
	"github.com/mosip/registration-client/native/internal/jre"
)

// RepairJre (migration.exe --repair-jre) replaces a jre/ that cannot be
// identified with the Java runtime the installed version ships, keeping
// everything else. _launcher.jar starts it when the client has already started
// on this installation (.startup-verified exists) and the JRE in the app root
// is neither Java 11 nor 21+, or unreadable: rolling back is no longer safe
// then, but lib/ and db/ are fine and only the runtime needs replacing.
//
// The launcher has already downloaded .artifacts/jre21.zip and verified it
// against the signature-verified root manifest. This exe cannot check
// signatures, so it re-checks the zip's SHA-256 against ./MANIFEST.MF, which
// catches corruption since that verification (not tampering with both files).
//
// Steps (nothing outside jre/, jre21_temp*/ and jre.broken/ is touched):
//  1. required major = Java-Version of ./MANIFEST.MF (21 when absent)
//  2. jre/ already that version -> ErrNothingToRepair, nothing changed
//  3. .artifacts/jre21.zip present and matching its ./MANIFEST.MF hash,
//     otherwise ErrRepairInputMissing, nothing changed
//  4. extract to jre21_temp.partial/, check it is the required version
//  5. jre/ -> jre.broken/, the extracted tree -> jre/ (put back on failure).
//     Like Migrate, the tree is promoted as extracted (runtime under jre/jre/);
//     run.bat flattens it on the next start.
//  6. delete jre.broken/ (best-effort)
//
// It never empties lib/, never restores anything from BackUp/, never touches
// db/, run.bat, the manifests, jre11/ or .startup-verified, and a failure
// never starts rollback.exe.
func RepairJre(base string) (RepairResult, error) {
	var (
		result       RepairResult
		jrePath      = filepath.Join(base, "jre")
		brokenJre    = filepath.Join(base, brokenJreDir)
		jre21Temp    = filepath.Join(base, "jre21_temp")
		jre21Partial = jre21Temp + ".partial"
		zipPath      = filepath.Join(base, ".artifacts", jre21ZipName)
		rootManifest = filepath.Join(base, "MANIFEST.MF")
	)

	result.RequiredMajor = java21
	if major, declared := manifestJavaMajor(rootManifest); declared && major > 0 {
		result.RequiredMajor = major
	}
	result.PreviousMajor = jre.DetectMajor(jrePath)
	log.Printf("repair-jre: jre/ major=%d, required major=%d", result.PreviousMajor, result.RequiredMajor)
	if result.PreviousMajor == result.RequiredMajor {
		return result, fmt.Errorf("%w: jre/ is already Java %d", ErrNothingToRepair, result.RequiredMajor)
	}

	if err := verifyRootArtifact(rootManifest, zipPath); err != nil {
		return result, err
	}

	// Always extract afresh from the verified zip: a jre21_temp/ left by an
	// earlier run cannot be checked against anything.
	for _, dir := range []string{jre21Partial, jre21Temp} {
		if err := fsops.RemoveAll(dir); err != nil {
			return result, fmt.Errorf("clear stale %s/: %w", filepath.Base(dir), err)
		}
	}
	log.Printf("repair-jre: extracting %s -> %s/", jre21ZipName, filepath.Base(jre21Partial))
	if err := fsops.Unzip(zipPath, jre21Partial); err != nil {
		_ = fsops.RemoveAll(jre21Partial)
		return result, fmt.Errorf("extract %s: %w", jre21ZipName, err)
	}
	// The extracted tree is promoted as it is, exactly like Migrate does: the
	// runtime sits under jre/jre/ until run.bat flattens it on the next start.
	if got := jre.DetectMajor(jre21Partial); got != result.RequiredMajor {
		_ = fsops.RemoveAll(jre21Partial)
		return result, fmt.Errorf("%s holds Java %d, not the required Java %d", jre21ZipName, got, result.RequiredMajor)
	}

	// Swap. Move the broken runtime aside rather than deleting it first, so a
	// failed promote can put it back and the install is never left without jre/.
	if err := fsops.RemoveAll(brokenJre); err != nil {
		_ = fsops.RemoveAll(jre21Partial)
		return result, fmt.Errorf("clear stale %s/: %w", brokenJreDir, err)
	}
	if fsops.Exists(jrePath) {
		if err := os.Rename(jrePath, brokenJre); err != nil {
			_ = fsops.RemoveAll(jre21Partial)
			return result, fmt.Errorf("move the damaged jre/ aside: %w", err)
		}
	}
	if err := os.Rename(jre21Partial, jrePath); err != nil {
		if fsops.Exists(brokenJre) && !fsops.Exists(jrePath) {
			if rbErr := os.Rename(brokenJre, jrePath); rbErr != nil {
				log.Printf("repair-jre: could not put the previous jre/ back: %v", rbErr)
			}
		}
		_ = fsops.RemoveAll(jre21Partial)
		return result, fmt.Errorf("put the new runtime in place: %w", err)
	}
	log.Printf("repair-jre: jre/ replaced with Java %d (run.bat flattens jre\\jre on the next start)", result.RequiredMajor)

	if fsops.Exists(brokenJre) {
		if err := fsops.RemoveAll(brokenJre); err != nil {
			log.Printf("repair-jre: could not delete %s/ (%v) - remove it by hand", brokenJreDir, err)
		}
	}
	result.Repaired = true
	return result, nil
}

// RepairResult reports what RepairJre found and did.
type RepairResult struct {
	// RequiredMajor is the Java major version ./MANIFEST.MF declares (21 when absent).
	RequiredMajor int
	// PreviousMajor is the major version jre/ reported before the repair (0 when unreadable or missing).
	PreviousMajor int
	// Repaired is true when jre/ was replaced.
	Repaired bool
}

// ErrNothingToRepair is returned when jre/ already is the required runtime.
var ErrNothingToRepair = errors.New("the Java runtime does not need repairing")

// ErrRepairInputMissing is returned, before anything is changed, when
// .artifacts/jre21.zip is missing, unlisted in ./MANIFEST.MF, or fails its hash.
var ErrRepairInputMissing = errors.New("no verified Java runtime package is available")

const (
	jre21ZipName = "jre21.zip"
	brokenJreDir = "jre.broken"
)

// verifyRootArtifact checks file against the SHA-256 listed for its name in
// the manifest at manifestPath. ManifestCreator writes upper-case hex.
func verifyRootArtifact(manifestPath, file string) error {
	name := filepath.Base(file)
	if !fsops.Exists(file) {
		return fmt.Errorf("%w: .artifacts/%s is missing", ErrRepairInputMissing, name)
	}
	want, ok := manifestEntryAttribute(manifestPath, name, "Content-Type")
	if !ok {
		return fmt.Errorf("%w: %s is not listed in MANIFEST.MF", ErrRepairInputMissing, name)
	}
	got, err := sha256File(file)
	if err != nil {
		return fmt.Errorf("%w: hash %s: %v", ErrRepairInputMissing, name, err)
	}
	if !strings.EqualFold(got, want) {
		return fmt.Errorf("%w: .artifacts/%s does not match its MANIFEST.MF hash", ErrRepairInputMissing, name)
	}
	return nil
}

func sha256File(path string) (string, error) {
	f, err := os.Open(path)
	if err != nil {
		return "", err
	}
	defer func() { _ = f.Close() }()
	h := sha256.New()
	if _, err := io.Copy(h, f); err != nil {
		return "", err
	}
	return hex.EncodeToString(h.Sum(nil)), nil
}

// manifestEntryAttribute returns attribute key of the per-entry section
// "Name: entry" in a JAR manifest. It joins continuation lines (a line that
// starts with one space continues the previous one): java.util.jar.Manifest
// wraps lines at 72 bytes, so "Content-Type: <64 hex>" always spans two lines.
func manifestEntryAttribute(path, entry, key string) (string, bool) {
	f, err := os.Open(path)
	if err != nil {
		return "", false
	}
	defer func() { _ = f.Close() }()

	var lines []string
	scanner := bufio.NewScanner(f)
	first := true
	for scanner.Scan() {
		line := strings.TrimRight(scanner.Text(), "\r")
		if first {
			line = strings.TrimPrefix(line, string(rune(0xFEFF)))
			first = false
		}
		if strings.HasPrefix(line, " ") && len(lines) > 0 && lines[len(lines)-1] != "" {
			lines[len(lines)-1] += line[1:]
			continue
		}
		lines = append(lines, line)
	}

	inEntry := false
	for _, line := range lines {
		if line == "" {
			inEntry = false
			continue
		}
		k, v, ok := strings.Cut(line, ":")
		if !ok {
			continue
		}
		k, v = strings.TrimSpace(k), strings.TrimSpace(v)
		if k == "Name" {
			inEntry = v == entry
			continue
		}
		if inEntry && k == key && v != "" {
			return v, true
		}
	}
	return "", false
}
