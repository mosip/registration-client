// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

//go:build windows

// Command rollback is the native executable: rollback.exe.
//
// Thin entrypoint over the shared upgrade logic. It restores the Registration
// Client to its pre-migration state after a failed or aborted Java 11 -> 21
// migration. It is invoked by migration.exe on failure, by _launcher.jar on an
// inconsistent-JRE startup, or manually by an operator. It is fully idempotent.
// Back on the Java 11 JRE it also restores the previous application (lib/ and
// ./MANIFEST.MF) from the old updater's backup, so run.bat starts the previous
// version and the upgrade is retried only when the operator chooses
// "Update now".
//
// The migration + rollback logic both live in ../../internal/upgrade.
package main

import (
	"errors"
	"fmt"
	"log"
	"os"
	"os/exec"
	"path/filepath"
	"syscall"
	"time"

	"github.com/mosip/registration-client/native/internal/appenv"
	"github.com/mosip/registration-client/native/internal/procwait"
	"github.com/mosip/registration-client/native/internal/ui"
	"github.com/mosip/registration-client/native/internal/upgrade"
)

const (
	dialogTitle = "Registration Client - Rollback"

	// launcherExitTimeout bounds the wait for the _launcher.jar JVM that started
	// this rollback (on an unidentifiable JRE) to exit; same bound as migration.exe.
	launcherExitTimeout = 60 * time.Second

	// notRestoredMessage is shown when jre/ is still Java 21 or later and there is no
	// jre11/ backup: the previous version cannot run there, so it was not
	// restored and the upgraded version stays in place.
	notRestoredMessage = "Rollback could not restore the previous version: the Java 21 runtime is " +
		"still in place and no usable Java 11 backup (jre11) was found. The upgraded version remains installed.\n\n" +
		"Start the application using run.bat."

	// restoredMessage is shown when the previous application version is back.
	// The previous version offers the update from its next start, or at once via
	// its "Check Updates" tile (it reads its update flag before checking).
	restoredMessage = "Rollback complete. The previous version has been restored. " +
		"Start the application using run.bat.\n\n" +
		"The update will be offered again from the next start, or right away through " +
		"Check Updates on the home screen after login."

	// alreadyStartedMessage is shown when .startup-verified exists: the upgraded
	// client has started and may have recorded data, so rollback changes nothing.
	alreadyStartedMessage = "Rollback is not available: version %s of the Registration Client has already " +
		"started successfully on this computer, and rolling back now could lose the data recorded since " +
		"the upgrade. Nothing was changed.\n\n" +
		"If the application cannot start, contact support or reinstall the Registration Client."

	// jreUnusableMessage is shown when jre/ is missing, unreadable or a version
	// other than 11 or 21+ and there is no jre11/ backup: the previous version
	// cannot run on it, so nothing in lib/ or db/ was changed.
	jreUnusableMessage = "Rollback could not restore the previous version: the Java runtime in the jre " +
		"folder is missing or damaged (%s), and no usable Java 11 backup (jre11) was found. The application " +
		"files and the database were not changed.\n\n" +
		"Please reinstall the Registration Client, or contact support."

	backupMissingMessage = "Rollback complete: the previous Java runtime has been restored, but the backup " +
		"of the previous application version was not found, so it could not be restored.\n\n" +
		"Starting run.bat will retry the upgrade."
)

func main() { os.Exit(run()) }

// run performs the rollback and returns the process exit code. Keeping os.Exit
// in main (not here) lets the deferred log-file close actually run.
func run() int {
	base, err := appenv.AppRoot()
	if err != nil {
		ui.ShowError(dialogTitle, "Could not determine the application directory: "+err.Error())
		return 1
	}

	// Best-effort file log in the app root (the windowsgui build has no console).
	if f, e := os.OpenFile(filepath.Join(base, "rollback.log"),
		os.O_CREATE|os.O_WRONLY|os.O_APPEND, 0o644); e == nil {
		defer func() { _ = f.Close() }()
		log.SetOutput(f)
	}
	log.Printf("rollback started, base=%s", base)

	// When _launcher.jar starts the rollback (the JRE in the app root cannot be
	// identified) it passes its PID and exits; until that JVM has fully
	// terminated Windows keeps jre/ and lib/_launcher.jar locked. Wait for it;
	// on a timeout carry on, and a still-locked file fails the rollback with its
	// usual "retry" dialog. Started by hand or by migration.exe there is no flag.
	if pid, ok := procwait.ParseWaitPID(os.Args[1:]); ok {
		log.Printf("waiting for the launcher JVM (pid %d) to exit", pid)
		if err := procwait.WaitForExit(pid, launcherExitTimeout); err != nil {
			log.Printf("could not confirm the launcher exited: %v - continuing", err)
		} else {
			log.Printf("launcher JVM has exited")
		}
	}

	result, err := upgrade.Rollback(base)
	if errors.Is(err, upgrade.ErrAlreadyStarted) {
		version, _ := upgrade.StartedVersion(base)
		log.Printf("rollback refused, nothing changed: %v", err)
		ui.ShowInfo(dialogTitle, fmt.Sprintf(alreadyStartedMessage, version))
		return 1
	}
	if err != nil {
		log.Printf("rollback FAILED: %v", err)
		ui.ShowError(dialogTitle,
			"Rollback failed: "+err.Error()+"\n\nYou can retry by running rollback.exe again.")
		return 1
	}

	if result.JreUnusable {
		detected := "version could not be read"
		if result.DetectedJre > 0 {
			detected = fmt.Sprintf("Java %d", result.DetectedJre)
		}
		log.Printf("rollback finished without restoring the previous version: jre/ is not usable (%s) and there is no jre11/ backup", detected)
		ui.ShowError(dialogTitle, fmt.Sprintf(jreUnusableMessage, detected))
		return 1
	}
	if result.BackupMissing {
		// The JRE is back on Java 11, but the previous application's jars could
		// not be found, so the next start re-runs the upgrade. Say so instead of
		// claiming the previous state is back.
		log.Printf("rollback completed, but the previous version could not be restored (backup missing)")
		ui.ShowInfo(dialogTitle, backupMissingMessage)
		return 0
	}
	if result.PreviousVersion == "" {
		// Still on Java 21 (no jre11/ to restore): the upgrade stays in place.
		// Say so instead of claiming the previous state is back.
		log.Printf("rollback finished without restoring the previous version: jre/ is Java 21 and there is no jre11/ backup")
		ui.ShowInfo(dialogTitle, notRestoredMessage)
		return 0
	}

	log.Printf("rollback completed successfully - version %s restored (database restored: %t)",
		result.PreviousVersion, result.DatabaseRestored)
	ui.ShowInfo(dialogTitle, restoredMessage)
	// The previous version never had migration.exe or rollback.exe; remove them
	// now the operator has closed the dialog. Best-effort: "Update now" copies
	// fresh ones in again.
	if err := removeMigrationTools(base); err != nil {
		log.Printf("could not remove migration.exe/rollback.exe: %v", err)
	}
	return 0
}

// removeMigrationTools deletes migration.exe and rollback.exe once this process
// has exited. Windows cannot delete a running executable, so a hidden cmd.exe,
// started in base (no path to quote), waits about a second and then deletes them.
func removeMigrationTools(base string) error {
	cmd := exec.Command("cmd.exe", "/D", "/C",
		"ping -n 2 127.0.0.1 >NUL & del /F /Q migration.exe rollback.exe")
	cmd.Dir = base
	cmd.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: 0x08000000} // CREATE_NO_WINDOW
	return cmd.Start()
}
