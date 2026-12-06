// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

// Package upgrade holds the shared logic for BOTH native upgrade executables in
// one place: the Java 11 -> 21 migration (T3 #809, built as migration.exe)
// and its inverse rollback (T4 #811, built as rollback.exe). Keeping the swap
// and its undo side by side makes them easy to read and keep in sync; the two
// cmd/ entrypoints are thin wrappers that call Migrate / Rollback.
//
// Both flows run outside the JVM (the swap deletes the very jre/ a JVM would
// hold open) and are idempotent/resumable.
package upgrade

import (
	"bytes"
	"fmt"
	"log"
	"os"
	"path/filepath"

	"github.com/mosip/registration-client/native/internal/fsops"
	"github.com/mosip/registration-client/native/internal/jre"
)

// Migrate performs the idempotent Java 11 -> 21 JRE migration against the app
// root (design registration-upgrade.md step 4 / issue #809).
//
// Guards (nothing is changed when either fails):
//   - .startup-verified exists: the migrated client has already started, so
//     there is nothing to migrate (ErrAlreadyStarted)
//   - a file it copies from .artifacts/ is missing (ErrMigrationInputsMissing)
//
// Steps:
//  1. extract .artifacts/jre21.zip -> jre21_temp/ (partial-safe; only if missing)
//  2. back up jre/ -> jre11/ (once, unless already on 21)
//  3. promote jre21_temp/ -> jre/ (remove old jre/, rename)
//  4. reset lib/ to just _launcher.jar
//  5. restore run.bat from .artifacts/
func Migrate(base string) error {
	jrePath := filepath.Join(base, "jre")
	jre11 := filepath.Join(base, "jre11")
	jre21Temp := filepath.Join(base, "jre21_temp")
	jre21Zip := filepath.Join(base, ".artifacts", "jre21.zip")
	lib := filepath.Join(base, "lib")
	launcherSrc := filepath.Join(base, ".artifacts", "_launcher.jar")
	launcherDst := filepath.Join(lib, "_launcher.jar")
	runBatSrc := filepath.Join(base, ".artifacts", "run.bat")
	runBatDst := filepath.Join(base, "run.bat")

	if err := refuseIfStarted(base); err != nil {
		return err
	}

	major := jre.DetectMajor(jrePath)
	log.Printf("current jre major=%d", major)
	oldJre := isOldJre(major)

	// Check every input before the first change: the lib/ reset below cannot
	// be undone, and a missing _launcher.jar after it leaves a client that
	// cannot start. jre21.zip is needed only when it still has to be extracted.
	needExtract := !fsops.Exists(jre21Temp) && oldJre
	inputs := []string{launcherSrc, runBatSrc}
	if needExtract {
		inputs = append(inputs, jre21Zip)
	}
	if err := requireMigrationInputs(inputs...); err != nil {
		return err
	}

	// Extract the new JRE FIRST, before touching jre/, so a failed extraction
	// never leaves the machine without a JRE. (Normally _launcher.jar already
	// extracted jre21_temp/ in step 3; this is the resume/fallback path.)
	//
	// Extract into a .partial sibling and only rename to jre21_temp/ on success.
	// jre21_temp/ existence therefore means a *complete* extraction: a hard
	// kill or power-loss mid-unzip leaves only jre21_temp.partial/ (discarded
	// and re-extracted on the next run) instead of a half-populated jre21_temp/
	// that the promote step would mistake for a finished JRE.
	if needExtract {
		log.Printf("extracting jre21.zip -> jre21_temp/")
		partial := jre21Temp + ".partial"
		if err := fsops.RemoveAll(partial); err != nil {
			return fmt.Errorf("clear stale jre21_temp.partial/: %w", err)
		}
		if err := fsops.Unzip(jre21Zip, partial); err != nil {
			return fmt.Errorf("extract jre21.zip: %w", err)
		}
		if err := os.Rename(partial, jre21Temp); err != nil {
			return fmt.Errorf("finalize jre21_temp/: %w", err)
		}
	}

	// Back up the old JRE once (rename jre/ -> jre11/) before it is replaced.
	// Guard on "older than 21" rather than "== 11" so that an undetectable
	// release (major 0) is still backed up instead of being deleted at promote
	// with no jre11/ to roll back to; and so a Java 21+ JRE is never mislabelled
	// as the jre11 backup. Skipped once jre11/ exists (idempotent).
	if oldJre && fsops.Exists(jrePath) && !fsops.Exists(jre11) {
		log.Printf("backing up jre/ -> jre11/ (detected major=%d)", major)
		if err := os.Rename(jrePath, jre11); err != nil {
			return fmt.Errorf("back up jre/: %w", err)
		}
	}

	// Promote the new JRE into jre/. MoveDir removes any existing jre/ (e.g. a
	// partially-populated one from a prior failed attempt) before the rename.
	if fsops.Exists(jre21Temp) {
		log.Printf("promoting jre21_temp/ -> jre/")
		if err := fsops.MoveDir(jre21Temp, jrePath); err != nil {
			return fmt.Errorf("promote jre21_temp/: %w", err)
		}
	}

	// lib/ must contain only _launcher.jar after migration; the new jars arrive
	// from .TEMP/ via run.bat on the next restart.
	log.Printf("resetting lib/ to _launcher.jar")
	if err := fsops.CleanContents(lib); err != nil {
		return fmt.Errorf("clean lib/: %w", err)
	}
	if err := fsops.CopyFile(launcherSrc, launcherDst); err != nil {
		return fmt.Errorf("copy _launcher.jar: %w", err)
	}

	// Restore the Java 21 run.bat into the app root.
	if err := fsops.CopyFile(runBatSrc, runBatDst); err != nil {
		return fmt.Errorf("copy run.bat: %w", err)
	}
	return nil
}

// ShouldRollback reports whether a failed Migrate warrants auto-invoking
// rollback.exe. It enforces the intent behind the design's rollback-trigger
// table (registration-upgrade.md step 4a): roll back only while jre/ is missing
// or partially populated — never once the JRE swap has already completed.
//
// The distinction matters for late-stage failures. The JRE swap (extract,
// back up, promote) can complete fully — jre/ is now a valid Java 21 — and yet
// Migrate still return an error from a later, non-destructive step such as the
// lib/ reset or the run.bat copy (e.g. an antivirus lock or a transient
// permission error). Rolling back there would delete the good Java 21 jre/ and
// restore Java 11, discarding real progress. Because migration.exe is
// idempotent/resumable, the correct recovery is simply to re-run it: it detects
// major==21, skips the swap, and retries only the failed tail steps. So when
// jre/ is already a complete Java 21, do NOT roll back.
//
// For every other failure (jre/ missing, partially populated, or still the
// untouched Java 11 from an early extract failure) rollback is invoked: it
// restores jre11/ if a backup exists and otherwise only performs the harmless
// cleanup the design expects (restore run.bat_jre11, empty .TEMP/, remove
// .artifacts/) — it never deletes jre/ without a backup to replace it.
func ShouldRollback(base string) bool {
	return isOldJre(jre.DetectMajor(filepath.Join(base, "jre")))
}

// RollbackResult reports what Rollback was able to restore, so the caller can
// tell the operator whether the previous application is back or only the JRE.
type RollbackResult struct {
	// PreviousVersion is the version restored from the old updater's backup
	// (lib/ and ./MANIFEST.MF); empty when no previous version was restored.
	PreviousVersion string
	// DatabaseRestored is true when db/ was restored from the same backup.
	DatabaseRestored bool
	// Jre11Unusable is true when jre11/ exists but is not a Java 11 runtime, so
	// it was not moved over jre/ (both were left as they are).
	Jre11Unusable bool
	// JreUnusable is true when, after the jre11/ restore step, jre/ is neither
	// Java 11 nor Java 21+ (missing, unreadable or another version): the
	// previous application cannot run on it, so it was not restored and lib/,
	// db/, run.bat and ./MANIFEST.MF were left as they are. jre21_temp/ and
	// .artifacts/ (jre21.zip) are kept too, for repairing jre/.
	JreUnusable bool
	// DetectedJre is the major version read from jre/ when JreUnusable is set
	// (0 when jre/ is missing or its version cannot be read).
	DetectedJre int
	// BackupMissing is true when the JRE is back on Java 11 but
	// no usable backup of the previous application was found, so lib/ still
	// holds the 1.3.0 launcher and the next start re-runs the migration.
	BackupMissing bool
}

// Rollback restores the Registration Client to its pre-migration state after a
// failed or aborted migration, or when an operator runs rollback.exe after a
// successful migration but before the first restart (design
// registration-upgrade.md step 4a / issue #811). It is fully idempotent (safe
// to run multiple times).
//
// Steps:
//  1. restore jre11/ -> jre/ (skip if no backup, or if jre11/ is not Java 11)
//  2. remove a stale jre21_temp.partial/, and jre21_temp/ unless jre/ is unusable
//  3. when jre/ is Java 11: restore run.bat_jre11 -> run.bat; when that backup is missing, the JRE
//     is back on Java 11 and run.bat is still the Java 21 one (or absent),
//     write the pre-1.3.0 run.bat instead
//  4. when jre/ is Java 11: restore the previous application from
//     the old updater's backup (<mosip.reg.rollback.path>/<version>_<date>/):
//     lib/ is replaced with the backup's lib/ (dropping _launcher.jar and the
//     1.3.0 files), db/ with the backup's db/ (so the database matches the
//     restored application), ./MANIFEST.MF is restored from the backup, and the 1.3.0
//     ./MANIFEST.MF.sig and .UNKNOWN_JARS are removed. Without this, run.bat
//     starts _launcher.jar (the only jar left in lib/), which sees the 1.3.0
//     manifest and silently re-runs the migration. With the previous manifest
//     back, the previous application starts, and its softwareUpdateHandler
//     offers the upgrade again through the normal "Update now / Update later"
//     prompt, so the migration is only retried when the operator chooses it.
//  5. empty .TEMP/, remove .TEMP.restore/, and .artifacts/ unless jre/ is unusable
//  6. invariant: ./MANIFEST.MF is either untouched or, when step 4 ran,
//     identical to the backup's copy
//
// When jre/ is Java 21 or later (no jre11/ to restore) the previous
// application cannot run, so lib/, db/, run.bat and ./MANIFEST.MF are left alone.
// When jre/ is unusable (missing, unreadable or older than 21 but not 11, with
// no usable jre11/), jre21_temp/ and .artifacts/ are kept as well: they hold
// the verified Java 21 runtime needed to repair jre/.
//
// Guard: when .startup-verified exists the upgraded client has already started
// and may have changed the database, so nothing is changed (ErrAlreadyStarted).
func Rollback(base string) (RollbackResult, error) {
	var (
		result       RollbackResult
		jrePath      = filepath.Join(base, "jre")
		jre11        = filepath.Join(base, "jre11")
		jre21Temp    = filepath.Join(base, "jre21_temp")
		jre21Partial = jre21Temp + ".partial"
		lib          = filepath.Join(base, "lib")
		db           = filepath.Join(base, dbDir)
		runBat       = filepath.Join(base, "run.bat")
		runBatJre11  = filepath.Join(base, "run.bat_jre11")
		tempDir      = filepath.Join(base, ".TEMP")
		tempRestore  = filepath.Join(base, ".TEMP.restore")
		artifacts    = filepath.Join(base, ".artifacts")
		stagedRunBat = filepath.Join(artifacts, "run.bat")
		manifest     = filepath.Join(base, "MANIFEST.MF")
		manifestSig  = filepath.Join(base, "MANIFEST.MF.sig")
		unknownJars  = filepath.Join(base, unknownJarsFile)
	)

	if err := refuseIfStarted(base); err != nil {
		return result, err
	}

	// Invariant guard: snapshot ./MANIFEST.MF so we can prove it is untouched
	// unless step 4 deliberately restored it.
	manifestBefore, manifestPresentBefore := snapshot(manifest)

	// 1) Restore the Java 11 JRE backup. Skip when absent (already rolled back,
	//    or migration never started) - never delete jre/ without a backup to
	//    replace it with. Skip too when jre11/ is not a Java 11 runtime
	//    (damaged, emptied, or not what migration.exe backed up): moving it
	//    would delete jre/ - possibly a working Java 21 - for a runtime that
	//    cannot start either version. It is left in place for support.
	jre11Usable := false
	if fsops.Exists(jre11) {
		if backupMajor := jre.DetectMajor(jre11); backupMajor != java11 {
			log.Printf("jre11/ is not a Java 11 runtime (detected major=%d) - skipping JRE restore, "+
				"jre/ and jre11/ left as they are", backupMajor)
			result.Jre11Unusable = true
		} else {
			jre11Usable = true
		}
	}
	if jre11Usable {
		log.Printf("restoring jre/ from jre11/")
		if err := fsops.MoveDir(jre11, jrePath); err != nil {
			return result, fmt.Errorf("restore jre/ from jre11/: %w", err)
		}
	} else if !result.Jre11Unusable {
		log.Printf("jre11/ backup absent - skipping JRE restore")
	}

	// Bringing back the previous APPLICATION only makes sense on the previous
	// JRE: the pre-1.3.0 jars and run.bat need Java 11. "Older than 21" is not
	// enough here: a jre/ that is missing, unreadable (major 0) or some other
	// version cannot run them either, and restoring them would replace the
	// 1.3.0 lib/ and db/ with an application that still cannot start.
	major := jre.DetectMajor(jrePath)
	previousCanRun := major == java11
	if !previousCanRun && isOldJre(major) {
		log.Printf("jre/ is not a usable Java 11 runtime (detected major=%d) and there is no usable jre11/ backup - "+
			"previous application not restored; lib/, db/, run.bat, ./MANIFEST.MF, jre21_temp/ and .artifacts/ left as they are", major)
		result.JreUnusable = true
		result.DetectedJre = major
	}

	// 2) Remove an interrupted extraction's jre21_temp.partial/ (nothing else
	//    reclaims it while on Java 11), and jre21_temp/ too unless the runtime
	//    is unusable: then a complete jre21_temp/ is recovery material, as are
	//    .artifacts/ (step 5b), and support needs them to repair jre/.
	for _, dir := range []string{jre21Temp, jre21Partial} {
		if dir == jre21Temp && result.JreUnusable {
			if fsops.Exists(dir) {
				log.Printf("jre/ is unusable - keeping jre21_temp/ for recovery")
			}
			continue
		}
		if fsops.Exists(dir) {
			log.Printf("removing %s/", filepath.Base(dir))
			if err := fsops.RemoveAll(dir); err != nil {
				return result, fmt.Errorf("remove %s/: %w", filepath.Base(dir), err)
			}
		}
	}

	// 3) Restore the Java 11 run.bat backup, only when the previous application
	//    can run (jre/ is Java 11). On Java 21+ the 1.3.0 lib/ stays in place
	//    and needs the Java 21 run.bat; on an unusable jre/ nothing is restored,
	//    and the Java 11 run.bat next to the 1.3.0 lib/ would only break every
	//    later start. run.bat_jre11 is kept in both cases.
	if previousCanRun && fsops.Exists(runBatJre11) {
		log.Printf("restoring run.bat from run.bat_jre11")
		if err := fsops.RestoreFile(runBatJre11, runBat); err != nil {
			return result, fmt.Errorf("restore run.bat: %w", err)
		}
	} else if previousCanRun && (!fsops.Exists(runBat) || isJava21RunBat(runBat, stagedRunBat)) {
		// No backup, and the app root holds the Java 21 run.bat (or none),
		// which cannot start the restored Java 11 JRE.
		log.Printf("run.bat_jre11 absent and run.bat is not a Java 11 script - writing the pre-1.3.0 run.bat")
		if err := os.WriteFile(runBat, []byte(legacyRunBat), 0o644); err != nil {
			return result, fmt.Errorf("write pre-1.3.0 run.bat: %w", err)
		}
	}

	// 4) Restore the previous application (lib/ + ./MANIFEST.MF) from the old
	//    updater's backup.
	var restoredManifest string
	if previousCanRun {
		backup, err := findPreviousBackup(base)
		if err != nil {
			return result, err
		}
		if backup == nil {
			log.Printf("no usable previous-version backup under %s - lib/ and ./MANIFEST.MF left as they are; "+
				"the next start will retry the upgrade", backupRoot(base))
			result.BackupMissing = true
		} else {
			log.Printf("restoring previous version %s from %s", backup.version, backup.dir)
			if err := restoreDir(backup.lib, lib); err != nil {
				return result, err
			}
			log.Printf("lib/ restored from backup")
			// The backup's db/ was taken together with its lib/, so restoring
			// both keeps the database in step with the application. The guard
			// above means the upgraded client has not started, so this does not
			// discard anything it recorded.
			if fsops.Exists(backup.db) {
				if err := restoreDir(backup.db, db); err != nil {
					return result, err
				}
				result.DatabaseRestored = true
				log.Printf("db/ restored from backup")
			} else {
				log.Printf("backup %s has no db/ - db/ left as it is", backup.dir)
			}
			// .UNKNOWN_JARS names the previous version's jars (the old updater
			// wrote it to delete them for 1.3.0). The pre-1.3.0 run.bat applies
			// it on every start and never deletes it, so it would wipe the jars
			// just restored.
			if fsops.Exists(unknownJars) {
				log.Printf("removing %s", unknownJarsFile)
				if err := os.Remove(unknownJars); err != nil {
					return result, fmt.Errorf("remove %s: %w", unknownJarsFile, err)
				}
			}
			if err := fsops.CopyFile(backup.manifest, manifest); err != nil {
				return result, fmt.Errorf("restore ./MANIFEST.MF from backup: %w", err)
			}
			restoredManifest = backup.manifest
			log.Printf("./MANIFEST.MF restored to version %s", backup.version)
			// The signature belongs to the 1.3.0 manifest just replaced. Left
			// behind, it would fail verification against a newer manifest the
			// next upgrade downloads (a hard "signature invalid" abort that
			// never re-downloads); the launcher fetches it again when missing.
			if fsops.Exists(manifestSig) {
				log.Printf("removing MANIFEST.MF.sig")
				if err := os.Remove(manifestSig); err != nil {
					return result, fmt.Errorf("remove MANIFEST.MF.sig: %w", err)
				}
			}
			result.PreviousVersion = backup.version
		}
	} else if !result.JreUnusable {
		log.Printf("jre/ is Java 21 or later - previous application not restored")
	}

	// 5) Empty the .TEMP/ staging directory (keep the directory) and drop the
	//    launcher's restore scratch directory.
	if fsops.Exists(tempDir) {
		log.Printf("cleaning .TEMP/")
		if err := fsops.CleanContents(tempDir); err != nil {
			return result, fmt.Errorf("clean .TEMP/: %w", err)
		}
	}
	if fsops.Exists(tempRestore) {
		log.Printf("removing .TEMP.restore/")
		if err := fsops.RemoveAll(tempRestore); err != nil {
			return result, fmt.Errorf("remove .TEMP.restore/: %w", err)
		}
	}

	// 5b) Remove the downloaded .artifacts/ (jre21.zip, run.bat, _launcher.jar).
	//     They are downloaded again if the operator retries the upgrade (design
	//     P8 / N12 / Scenario 5; mirrors step-6 cleanup). The rollback.exe
	//     binary lives in the app root (design step 6 lists it separately from
	//     .artifacts/), not inside .artifacts/, so removing .artifacts/ does not
	//     delete the executing binary.
	//     Kept when jre/ is unusable: jre21.zip is the verified Java 21 runtime
	//     needed to repair it.
	if result.JreUnusable {
		if fsops.Exists(artifacts) {
			log.Printf("jre/ is unusable - keeping .artifacts/ for recovery")
		}
	} else if fsops.Exists(artifacts) {
		log.Printf("removing .artifacts/")
		if err := fsops.RemoveAll(artifacts); err != nil {
			return result, fmt.Errorf("remove .artifacts/: %w", err)
		}
	}

	// 6) Verify ./MANIFEST.MF: identical to the restored backup, or untouched.
	if restoredManifest != "" {
		want, err := os.ReadFile(restoredManifest)
		if err != nil {
			return result, fmt.Errorf("re-read backup MANIFEST.MF: %w", err)
		}
		got, err := os.ReadFile(manifest)
		if err != nil || !bytes.Equal(got, want) {
			return result, fmt.Errorf("invariant violated: ./MANIFEST.MF does not match the restored backup")
		}
		return result, nil
	}
	manifestAfter, manifestPresentAfter := snapshot(manifest)
	if manifestPresentBefore != manifestPresentAfter || manifestBefore != manifestAfter {
		return result, fmt.Errorf("invariant violated: ./MANIFEST.MF changed during rollback")
	}
	return result, nil
}

// snapshot returns a stable size+modtime fingerprint of path and whether it
// exists, used to assert ./MANIFEST.MF is untouched.
func snapshot(path string) (fingerprint string, present bool) {
	fi, err := os.Stat(path)
	if err != nil {
		return "", false
	}
	return fmt.Sprintf("%d:%d", fi.Size(), fi.ModTime().UnixNano()), true
}
