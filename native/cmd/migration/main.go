// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

// Command migration is the native executable: migration.exe.
//
// Thin entrypoint over the shared upgrade logic. It performs the Java 11 -> 21
// JRE swap from outside the JVM (the swap deletes the very jre/ a JVM would hold
// open). It is launched by _launcher.jar (which then exits the JVM) and is
// idempotent/resumable. On failure it auto-invokes rollback.exe (T4).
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
	"time"

	"github.com/mosip/registration-client/native/internal/appenv"
	"github.com/mosip/registration-client/native/internal/fsops"
	"github.com/mosip/registration-client/native/internal/procwait"
	"github.com/mosip/registration-client/native/internal/ui"
	"github.com/mosip/registration-client/native/internal/upgrade"
)

const (
	dialogTitle    = "Registration Client - JRE Migration"
	successMessage = "JRE migration complete. Please start the application using run.bat."

	// repairFlag selects the JRE repair mode (upgrade.RepairJre): replace an
	// unidentifiable jre/ with the runtime the installed version ships, keeping
	// lib/, db/ and everything else. _launcher.jar passes it when the client has
	// already started; it never runs the migration and never starts rollback.exe.
	repairFlag = "--repair-jre"

	repairedMessage = "The Java runtime has been repaired (Java %d). Start the application using run.bat."

	nothingToRepairMessage = "The Java runtime is already Java %d, so there is nothing to repair. " +
		"Nothing was changed.\n\nStart the application using run.bat."

	repairNotStartedMessage = "The Java runtime could not be repaired: %v\n\nNothing was changed. " +
		"Start the application while connected to the network to retry, or reinstall the Registration Client."

	repairFailedMessage = "The Java runtime could not be repaired: %v\n\nNothing was rolled back. " +
		"Start the application while connected to the network to retry, or reinstall the Registration Client."

	// alreadyStartedMessage is shown when .startup-verified exists: the migrated
	// client has already started, so migrating again would only empty lib/.
	alreadyStartedMessage = "The Registration Client has already been migrated to Java 21, and version %s has " +
		"started successfully on this computer. Nothing was changed.\n\n" +
		"Start the application using run.bat."

	// A JVM normally exits within a second or two of System.exit; this only bounds a hung one.
	launcherExitTimeout = 60 * time.Second
)

func main() { os.Exit(run()) }

// run performs the migration and returns the process exit code. Keeping os.Exit
// in main (not here) lets the deferred log-file close actually run.
func run() int {
	base, err := appenv.AppRoot()
	if err != nil {
		ui.ShowError(dialogTitle, "Could not determine the application directory: "+err.Error())
		return 1
	}

	if f, e := os.OpenFile(filepath.Join(base, "migration.log"),
		os.O_CREATE|os.O_WRONLY|os.O_APPEND, 0o644); e == nil {
		defer func() { _ = f.Close() }()
		log.SetOutput(f)
	}
	log.Printf("migration started, base=%s", base)

	// The launcher JVM that started us may still be exiting, holding jre/ and
	// lib/_launcher.jar open. Wait for it; on a timeout carry on, and a still-locked
	// jre/ fails the swap below and rolls back as before.
	if pid, ok := procwait.ParseWaitPID(os.Args[1:]); ok {
		log.Printf("waiting for the launcher JVM (pid %d) to exit", pid)
		if err := procwait.WaitForExit(pid, launcherExitTimeout); err != nil {
			log.Printf("could not confirm the launcher exited: %v - continuing", err)
		} else {
			log.Printf("launcher JVM has exited")
		}
	}

	if hasFlag(os.Args[1:], repairFlag) {
		return repairJre(base)
	}

	if err := upgrade.Migrate(base); err != nil {
		if errors.Is(err, upgrade.ErrAlreadyStarted) {
			version, _ := upgrade.StartedVersion(base)
			log.Printf("migration refused, nothing changed: %v", err)
			ui.ShowInfo(dialogTitle, fmt.Sprintf(alreadyStartedMessage, version))
			return 0
		}
		log.Printf("migration FAILED: %v", err)
		// Design step 4a: auto-invoke rollback.exe on failure, EXCEPT once the
		// JRE swap has already completed (jre/ is a valid Java 21). A late-stage
		// failure after the swap (lib/ reset or run.bat copy) must NOT roll back
		// — that would downgrade a good swap. migration.exe is not run again:
		// on the next start the launcher is on Java 21, run.bat copies the
		// staged .TEMP/ into lib/ (left-over previous-version jars are removed
		// by ClientPreLoader as unrecognised files), and the launcher's normal
		// startup restores run.bat from the root manifest. If nothing was
		// staged, the launcher downloads the lib instead (design step 5).
		if !upgrade.ShouldRollback(base) {
			log.Printf("skipping rollback: JRE swap intact, migration is re-runnable")
			if errors.Is(err, upgrade.ErrMigrationInputsMissing) {
				// Refused before any change: lib/ and run.bat are as they were.
				ui.ShowError(dialogTitle,
					"Migration could not start: "+err.Error()+
						"\n\nNothing was changed. Start the application using run.bat.")
				return 1
			}
			ui.ShowError(dialogTitle,
				"Migration could not be completed: "+err.Error()+
					"\n\nThe JRE is already in place and nothing was rolled back. "+
					"Please restart the application to finish the migration.")
			return 1
		}
		// Scenarios 1 & 5: restore the previous state; rollback.exe shows its own dialog.
		if rbErr := invokeRollback(base); rbErr != nil {
			log.Printf("could not launch rollback.exe: %v", rbErr)
			ui.ShowError(dialogTitle,
				"Migration failed: "+err.Error()+"\n\nRollback could not be started: "+rbErr.Error())
		}
		return 1
	}

	log.Printf("migration completed successfully")
	ui.ShowInfo(dialogTitle, successMessage)
	return 0
}

// invokeRollback fire-and-forget launches rollback.exe from the app root.
func invokeRollback(base string) error {
	rb := filepath.Join(base, "rollback.exe")
	if !fsops.Exists(rb) {
		return fmt.Errorf("rollback.exe not found at %s", rb)
	}
	log.Printf("auto-invoking rollback.exe")
	return exec.Command(rb).Start()
}

// repairJre runs the --repair-jre mode and returns the exit code. It shares
// nothing with the migration path below it: no lib/ reset, no rollback.
func repairJre(base string) int {
	log.Printf("repair-jre requested")
	result, err := upgrade.RepairJre(base)
	switch {
	case err == nil:
		log.Printf("repair-jre completed: Java %d -> Java %d", result.PreviousMajor, result.RequiredMajor)
		ui.ShowInfo(dialogTitle, fmt.Sprintf(repairedMessage, result.RequiredMajor))
		return 0
	case errors.Is(err, upgrade.ErrNothingToRepair):
		log.Printf("repair-jre: %v - nothing changed", err)
		ui.ShowInfo(dialogTitle, fmt.Sprintf(nothingToRepairMessage, result.RequiredMajor))
		return 0
	case errors.Is(err, upgrade.ErrRepairInputMissing):
		log.Printf("repair-jre refused, nothing changed: %v", err)
		ui.ShowError(dialogTitle, fmt.Sprintf(repairNotStartedMessage, err))
		return 1
	default:
		log.Printf("repair-jre FAILED: %v", err)
		ui.ShowError(dialogTitle, fmt.Sprintf(repairFailedMessage, err))
		return 1
	}
}

// hasFlag reports whether flag appears in args.
func hasFlag(args []string, flag string) bool {
	for _, a := range args {
		if a == flag {
			return true
		}
	}
	return false
}
