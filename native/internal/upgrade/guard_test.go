// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package upgrade

import (
	"errors"
	"os"
	"path/filepath"
	"testing"
)

// Guards for running migration.exe / rollback.exe on a client that has already
// been migrated and started, the Java 21+ comparisons, and the db/ restore.

// stageStartedAppRoot builds a client that finished the 1.2.0.2 -> 1.3.0
// migration and has started successfully: Java 21 jre/, a populated 1.3.0
// lib/, .startup-verified written, and the step 6 cleanup done (.artifacts/,
// run.bat_jre11 gone). jre11/ is still there: it is removed on a later start.
func stageStartedAppRoot(t *testing.T) string {
	t.Helper()
	base := t.TempDir()
	writeJre(t, filepath.Join(base, "jre"), "21.0.3", "jre21")
	writeJre(t, filepath.Join(base, "jre11"), "11.0.20", "jre11")
	mustWrite(t, filepath.Join(base, "lib", "_launcher.jar"), "launcher")
	mustWrite(t, filepath.Join(base, "lib", "registration-client-1.3.0.jar"), "rc130")
	mustWrite(t, filepath.Join(base, "lib", "MANIFEST.MF"), "Manifest-Version: 1.3.0\n")
	mustWrite(t, filepath.Join(base, "db", "reg", "seg0.dat"), "db130")
	mustWrite(t, filepath.Join(base, "MANIFEST.MF"), newManifest)
	mustWrite(t, filepath.Join(base, "run.bat"), java21RunBat)
	mustWrite(t, filepath.Join(base, startupVerifiedFile), "1.3.0")
	stageBackup(t, filepath.Join(base, filepath.FromSlash(defaultBackupRel)), oldManifest)
	return base
}

func assertStartedAppRootUntouched(t *testing.T, base string) {
	t.Helper()
	assertContent(t, filepath.Join(base, "jre", "marker.txt"), "jre21")
	assertContent(t, filepath.Join(base, "jre11", "marker.txt"), "jre11")
	assertContent(t, filepath.Join(base, "lib", "_launcher.jar"), "launcher")
	assertContent(t, filepath.Join(base, "lib", "registration-client-1.3.0.jar"), "rc130")
	assertContent(t, filepath.Join(base, "lib", "MANIFEST.MF"), "Manifest-Version: 1.3.0\n")
	assertContent(t, filepath.Join(base, "db", "reg", "seg0.dat"), "db130")
	assertContent(t, filepath.Join(base, "MANIFEST.MF"), newManifest)
	assertContent(t, filepath.Join(base, "run.bat"), java21RunBat)
}

func TestRollback_AfterStartupVerified_RefusesAndChangesNothing(t *testing.T) {
	base := stageStartedAppRoot(t)
	mustWrite(t, filepath.Join(base, ".TEMP", "pending.jar"), "pending")

	result, err := Rollback(base)
	if !errors.Is(err, ErrAlreadyStarted) {
		t.Fatalf("Rollback err = %v, want ErrAlreadyStarted", err)
	}
	if result.PreviousVersion != "" || result.DatabaseRestored {
		t.Errorf("result = %+v, want nothing restored", result)
	}
	assertStartedAppRootUntouched(t, base)
	// Not even the harmless cleanup runs: a staged update survives.
	assertContent(t, filepath.Join(base, ".TEMP", "pending.jar"), "pending")
}

func TestRollback_EmptyStartupVerifiedMarker_StillRefuses(t *testing.T) {
	base := stageStartedAppRoot(t)
	mustWrite(t, filepath.Join(base, startupVerifiedFile), "")

	if _, err := Rollback(base); !errors.Is(err, ErrAlreadyStarted) {
		t.Fatalf("Rollback err = %v, want ErrAlreadyStarted for an empty marker", err)
	}
	if version, started := StartedVersion(base); !started || version != "unknown" {
		t.Errorf("StartedVersion = (%q, %t), want (\"unknown\", true)", version, started)
	}
	assertStartedAppRootUntouched(t, base)
}

func TestRollback_RestoresDbFromTheSameBackup(t *testing.T) {
	base := stageMigratedAppRoot(t)
	mustWrite(t, filepath.Join(base, "db", "reg", "seg0.dat"), "live-db")
	mustWrite(t, filepath.Join(base, "db", "reg", "extra.dat"), "only-in-live-db")

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	if !result.DatabaseRestored {
		t.Error("DatabaseRestored = false, want true")
	}
	assertPreviousVersionRestored(t, base)
	// db/ is exactly the backup's db/.
	assertContent(t, filepath.Join(base, "db", "reg", "seg0.dat"), "db")
	assertAbsent(t, filepath.Join(base, "db", "reg", "extra.dat"))
	assertAbsent(t, filepath.Join(base, "db.rollback"))
}

func TestRollback_BackupWithoutDb_LeavesDbAlone(t *testing.T) {
	base := stageMigratedAppRoot(t)
	backup := filepath.Join(base, filepath.FromSlash(defaultBackupRel))
	if err := removeAll(filepath.Join(backup, "db")); err != nil {
		t.Fatal(err)
	}
	mustWrite(t, filepath.Join(base, "db", "reg", "seg0.dat"), "live-db")

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	if result.DatabaseRestored {
		t.Error("DatabaseRestored = true, want false when the backup has no db/")
	}
	assertPreviousVersionRestored(t, base)
	assertContent(t, filepath.Join(base, "db", "reg", "seg0.dat"), "live-db")
}

func TestRollback_LaterJre_IsNotTreatedAsOld(t *testing.T) {
	// A JRE newer than 21 (from a future update) with no jre11/: the previous
	// application must not be put back over it.
	base := t.TempDir()
	writeJre(t, filepath.Join(base, "jre"), "25.0.1", "jre25")
	mustWrite(t, filepath.Join(base, "lib", "_launcher.jar"), "launcher")
	mustWrite(t, filepath.Join(base, "db", "reg", "seg0.dat"), "live-db")
	mustWrite(t, filepath.Join(base, "MANIFEST.MF"), newManifest)
	mustWrite(t, filepath.Join(base, "run.bat"), java21RunBat)
	stageBackup(t, filepath.Join(base, filepath.FromSlash(defaultBackupRel)), oldManifest)

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	if result.PreviousVersion != "" || result.DatabaseRestored || result.BackupMissing {
		t.Errorf("result = %+v, want nothing restored on Java 25", result)
	}
	assertContent(t, filepath.Join(base, "jre", "marker.txt"), "jre25")
	assertContent(t, filepath.Join(base, "lib", "_launcher.jar"), "launcher")
	assertContent(t, filepath.Join(base, "db", "reg", "seg0.dat"), "live-db")
	assertContent(t, filepath.Join(base, "MANIFEST.MF"), newManifest)
	assertContent(t, filepath.Join(base, "run.bat"), java21RunBat)
}

func TestMigrate_AfterStartupVerified_RefusesAndChangesNothing(t *testing.T) {
	base := stageStartedAppRoot(t)

	if err := Migrate(base); !errors.Is(err, ErrAlreadyStarted) {
		t.Fatalf("Migrate err = %v, want ErrAlreadyStarted", err)
	}
	assertStartedAppRootUntouched(t, base)
}

func TestMigrate_Java21WithoutArtifacts_DoesNotEmptyLib(t *testing.T) {
	// The first start ran the step 6 cleanup (.artifacts/ gone) but crashed
	// before the login screen, so there is no marker. Running a kept
	// migration.exe used to empty lib/ and then fail, leaving no _launcher.jar.
	base := stageStartedAppRoot(t)
	if err := removeAll(filepath.Join(base, startupVerifiedFile)); err != nil {
		t.Fatal(err)
	}

	err := Migrate(base)
	if !errors.Is(err, ErrMigrationInputsMissing) {
		t.Fatalf("Migrate err = %v, want ErrMigrationInputsMissing", err)
	}
	assertStartedAppRootUntouched(t, base)
	if ShouldRollback(base) {
		t.Error("ShouldRollback = true on Java 21; the refused run must not trigger a rollback")
	}
}

func TestMigrate_Java11MissingJre21Zip_ChangesNothing(t *testing.T) {
	base := t.TempDir()
	writeJre(t, filepath.Join(base, "jre"), "11.0.20", "jre11")
	mustWrite(t, filepath.Join(base, "lib", "registration-client-1.2.0.2.jar"), "rc1202")
	mustWrite(t, filepath.Join(base, ".artifacts", "_launcher.jar"), "launcher")
	mustWrite(t, filepath.Join(base, ".artifacts", "run.bat"), java21RunBat)

	err := Migrate(base)
	if !errors.Is(err, ErrMigrationInputsMissing) {
		t.Fatalf("Migrate err = %v, want ErrMigrationInputsMissing", err)
	}
	assertContent(t, filepath.Join(base, "jre", "marker.txt"), "jre11")
	assertAbsent(t, filepath.Join(base, "jre11"))
	assertContent(t, filepath.Join(base, "lib", "registration-client-1.2.0.2.jar"), "rc1202")
}

func TestMigrate_LaterJre_IsNotBackedUpAsJre11(t *testing.T) {
	base := t.TempDir()
	writeJre(t, filepath.Join(base, "jre"), "25.0.1", "jre25")
	mustWrite(t, filepath.Join(base, "lib", "old.jar"), "old")
	mustWrite(t, filepath.Join(base, ".artifacts", "_launcher.jar"), "launcher")
	mustWrite(t, filepath.Join(base, ".artifacts", "run.bat"), java21RunBat)

	if err := Migrate(base); err != nil {
		t.Fatalf("Migrate: %v", err)
	}
	assertContent(t, filepath.Join(base, "jre", "marker.txt"), "jre25")
	assertAbsent(t, filepath.Join(base, "jre11"))
	assertContent(t, filepath.Join(base, "lib", "_launcher.jar"), "launcher")
	assertAbsent(t, filepath.Join(base, "lib", "old.jar"))
}

func TestShouldRollback_ComparesWithJava21(t *testing.T) {
	for _, tc := range []struct {
		version string
		want    bool
	}{
		{"11.0.20", true},
		{"17.0.9", true},
		{"21.0.3", false},
		{"25.0.1", false},
	} {
		base := t.TempDir()
		writeJre(t, filepath.Join(base, "jre"), tc.version, "jre")
		if got := ShouldRollback(base); got != tc.want {
			t.Errorf("ShouldRollback(Java %s) = %t, want %t", tc.version, got, tc.want)
		}
	}
	// An undetectable JRE still counts as old.
	if !ShouldRollback(t.TempDir()) {
		t.Error("ShouldRollback(no jre/) = false, want true")
	}
}

// stageBrokenJreAppRoot builds a migrated, not-yet-started client whose jre/
// cannot run the previous application and that has no jre11/ backup.
func stageBrokenJreAppRoot(t *testing.T) string {
	t.Helper()
	base := stageMigratedAppRoot(t)
	if err := removeAll(filepath.Join(base, "jre11")); err != nil {
		t.Fatal(err)
	}
	mustWrite(t, filepath.Join(base, "db", "reg", "seg0.dat"), "live-db")
	mustWrite(t, filepath.Join(base, "jre21_temp", "release"), "JAVA_VERSION=\"21.0.3\"\n")
	return base
}

func assertNothingRestoredOnBrokenJre(t *testing.T, base string, result RollbackResult, wantMajor int) {
	t.Helper()
	if !result.JreUnusable || result.DetectedJre != wantMajor {
		t.Errorf("result = %+v, want JreUnusable with DetectedJre %d", result, wantMajor)
	}
	if result.PreviousVersion != "" || result.DatabaseRestored || result.BackupMissing {
		t.Errorf("result = %+v, want nothing restored", result)
	}
	// The 1.3.0 application and database are kept; nothing from the backup is put over them.
	assertContent(t, filepath.Join(base, "lib", "_launcher.jar"), "launcher")
	assertAbsent(t, filepath.Join(base, "lib", "registration-client-1.2.0.2.jar"))
	assertContent(t, filepath.Join(base, "db", "reg", "seg0.dat"), "live-db")
	assertContent(t, filepath.Join(base, "MANIFEST.MF"), newManifest)
	assertContent(t, filepath.Join(base, "MANIFEST.MF.sig"), "sig130")
	assertContent(t, filepath.Join(base, ".UNKNOWN_JARS"),
		"registration-client-1.2.0.2.jar\nregistration-services-1.2.0.2.jar")
	// The verified Java 21 runtime is kept for repairing jre/.
	assertContent(t, filepath.Join(base, "jre21_temp", "release"), "JAVA_VERSION=\"21.0.3\"\n")
	assertContent(t, filepath.Join(base, ".artifacts", "jre21.zip"), "zip")
	assertContent(t, filepath.Join(base, ".artifacts", "run.bat"), java21RunBat)
}

func TestRollback_UnreadableJreWithoutBackup_RestoresNothing(t *testing.T) {
	base := stageBrokenJreAppRoot(t)
	if err := removeAll(filepath.Join(base, "jre", "release")); err != nil {
		t.Fatal(err)
	}

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	assertNothingRestoredOnBrokenJre(t, base, result, 0)
	// The Java 11 run.bat would not start the 1.3.0 lib/ that is kept.
	assertContent(t, filepath.Join(base, "run.bat"), java21RunBat)
	assertContent(t, filepath.Join(base, "run.bat_jre11"), java11RunBat)
}

// Review point 3: with jre/ on an unusable version and no jre11/, rollback
// must not swap in the Java 11 run.bat or delete the Java 21 recovery files,
// so that "the application files and the database were not changed" holds.
func TestRollback_UnusableJre_KeepsRunBatAndJava21Recovery(t *testing.T) {
	base := stageBrokenJreAppRoot(t)
	writeJre(t, filepath.Join(base, "jre"), "17.0.9", "jre17")
	mustWrite(t, filepath.Join(base, "jre21_temp.partial", "x"), "partial")

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	assertNothingRestoredOnBrokenJre(t, base, result, 17)
	assertContent(t, filepath.Join(base, "run.bat"), java21RunBat)
	assertContent(t, filepath.Join(base, "run.bat_jre11"), java11RunBat)
	assertContent(t, filepath.Join(base, "jre", "marker.txt"), "jre17")
	// An interrupted extraction is still discarded.
	assertAbsent(t, filepath.Join(base, "jre21_temp.partial"))

	// Idempotent: a second run changes nothing more.
	if _, err := Rollback(base); err != nil {
		t.Fatalf("second Rollback: %v", err)
	}
	assertNothingRestoredOnBrokenJre(t, base, result, 17)
	assertContent(t, filepath.Join(base, "run.bat"), java21RunBat)
}

func TestRollback_MissingJreWithoutBackup_RestoresNothingAndWritesNoRunBat(t *testing.T) {
	base := stageBrokenJreAppRoot(t)
	if err := removeAll(filepath.Join(base, "jre")); err != nil {
		t.Fatal(err)
	}
	if err := removeAll(filepath.Join(base, "run.bat_jre11")); err != nil {
		t.Fatal(err)
	}

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	assertNothingRestoredOnBrokenJre(t, base, result, 0)
	// The pre-1.3.0 run.bat is not written for a runtime that is not there.
	assertContent(t, filepath.Join(base, "run.bat"), java21RunBat)
}

func TestRollback_OtherJreVersionWithoutBackup_RestoresNothing(t *testing.T) {
	base := stageBrokenJreAppRoot(t)
	writeJre(t, filepath.Join(base, "jre"), "17.0.9", "jre17")

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	assertNothingRestoredOnBrokenJre(t, base, result, 17)
	assertContent(t, filepath.Join(base, "jre", "marker.txt"), "jre17")
}

func TestRollback_Java11JreWithoutBackup_StillRestoresPreviousVersion(t *testing.T) {
	// jre11/ already moved back by an earlier run (design N12): jre/ is Java 11.
	base := stageMigratedAppRoot(t)
	if err := removeAll(filepath.Join(base, "jre")); err != nil {
		t.Fatal(err)
	}
	if err := os.Rename(filepath.Join(base, "jre11"), filepath.Join(base, "jre")); err != nil {
		t.Fatal(err)
	}

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	if result.JreUnusable || result.PreviousVersion != "1.2.0.2" {
		t.Errorf("result = %+v, want the previous version restored", result)
	}
	assertPreviousVersionRestored(t, base)
}

func TestRollback_DamagedJre11_KeepsWorkingJava21AndRestoresNothing(t *testing.T) {
	// jre11/ has lost its release file (damaged/emptied). Moving it would
	// delete the working Java 21 jre/ for a runtime that cannot start.
	base := stageMigratedAppRoot(t)
	if err := removeAll(filepath.Join(base, "jre11", "release")); err != nil {
		t.Fatal(err)
	}

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	if !result.Jre11Unusable {
		t.Error("Jre11Unusable = false, want true")
	}
	if result.JreUnusable || result.PreviousVersion != "" || result.DatabaseRestored {
		t.Errorf("result = %+v, want nothing restored and jre/ still usable", result)
	}
	assertContent(t, filepath.Join(base, "jre", "marker.txt"), "jre21")
	assertContent(t, filepath.Join(base, "jre11", "marker.txt"), "jre11")
	assertContent(t, filepath.Join(base, "lib", "_launcher.jar"), "launcher")
	assertContent(t, filepath.Join(base, "MANIFEST.MF"), newManifest)
	// The upgrade stays in place, so it keeps its Java 21 run.bat.
	assertContent(t, filepath.Join(base, "run.bat"), java21RunBat)
}

func TestRollback_Jre11HoldingAnotherVersion_IsNotMoved(t *testing.T) {
	base := stageMigratedAppRoot(t)
	writeJre(t, filepath.Join(base, "jre11"), "17.0.9", "jre17")

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	if !result.Jre11Unusable || result.PreviousVersion != "" {
		t.Errorf("result = %+v, want jre11/ rejected and nothing restored", result)
	}
	assertContent(t, filepath.Join(base, "jre", "marker.txt"), "jre21")
	assertContent(t, filepath.Join(base, "jre11", "marker.txt"), "jre17")
}

func TestRollback_DamagedJre11AndBrokenJre_ReportsUnusableRuntime(t *testing.T) {
	base := stageMigratedAppRoot(t)
	if err := removeAll(filepath.Join(base, "jre11", "release")); err != nil {
		t.Fatal(err)
	}
	if err := removeAll(filepath.Join(base, "jre")); err != nil {
		t.Fatal(err)
	}

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	if !result.Jre11Unusable || !result.JreUnusable || result.PreviousVersion != "" {
		t.Errorf("result = %+v, want both runtimes reported unusable and nothing restored", result)
	}
	assertContent(t, filepath.Join(base, "jre11", "marker.txt"), "jre11")
	assertContent(t, filepath.Join(base, "lib", "_launcher.jar"), "launcher")
	assertContent(t, filepath.Join(base, "MANIFEST.MF"), newManifest)
}

func TestRollback_SkipsBackupThatDeclaresAnotherJavaVersion(t *testing.T) {
	// Two backups: the newest declares Java-Version 21 (a 1.3.0+ backup whose
	// lib/ happens to have no _launcher.jar); the older one is the real 1.2.0.2.
	base := stageMigratedAppRoot(t)
	newer := filepath.Join(base, "BackUp", "1.3.0_2026-12-01 09-00-00.000Z")
	stageBackup(t, newer, "Manifest-Version: 1.3.0\r\nJava-Version: 21.0.3\r\n\r\n")

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	if result.PreviousVersion != "1.2.0.2" {
		t.Errorf("PreviousVersion = %q, want 1.2.0.2 (the Java 21 backup must be skipped)", result.PreviousVersion)
	}
	assertPreviousVersionRestored(t, base)
}

func TestRollback_BackupDeclaringJava11_IsUsed(t *testing.T) {
	base := stageMigratedAppRoot(t)
	backup := filepath.Join(base, filepath.FromSlash(defaultBackupRel))
	mustWrite(t, filepath.Join(backup, "MANIFEST.MF"), "Manifest-Version: 1.2.0.2\r\nJava-Version: 11.0.8\r\n\r\n")

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	if result.PreviousVersion != "1.2.0.2" {
		t.Errorf("PreviousVersion = %q, want 1.2.0.2", result.PreviousVersion)
	}
}

func TestManifestJavaMajor(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "MANIFEST.MF")
	mustWrite(t, path, string(rune(0xFEFF))+"Manifest-Version: 1.3.0\r\nJava-Version: 21.0.3\r\n\r\nName: run.bat\r\nJava-Version: 99\r\n")
	if major, ok := manifestJavaMajor(path); !ok || major != 21 {
		t.Errorf("manifestJavaMajor = (%d, %t), want (21, true)", major, ok)
	}
	mustWrite(t, path, oldManifest)
	if _, ok := manifestJavaMajor(path); ok {
		t.Error("manifestJavaMajor reported a Java-Version for a pre-1.3.0 manifest")
	}
}

// After the swap jre/ holds the runtime under jre/jre/ (jre21.zip's layout)
// until run.bat flattens it. That is a complete Java 21: a later migration
// step failing in that window must not roll it back, and rollback must not
// call it damaged.
func TestShouldRollback_NestedJava21AfterSwap_DoesNotRollBack(t *testing.T) {
	base := t.TempDir()
	writeJre(t, filepath.Join(base, "jre", "jre"), "21.0.3", "nested21")
	if ShouldRollback(base) {
		t.Fatal("ShouldRollback = true for a nested Java 21 awaiting run.bat's flatten")
	}
}

func TestRollback_NestedJava21WithoutJre11_KeepsUpgradeAndIsNotDamaged(t *testing.T) {
	base := stageMigratedAppRoot(t)
	if err := removeAll(filepath.Join(base, "jre11")); err != nil {
		t.Fatal(err)
	}
	if err := removeAll(filepath.Join(base, "jre")); err != nil {
		t.Fatal(err)
	}
	writeJre(t, filepath.Join(base, "jre", "jre"), "21.0.3", "nested21")

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	if result.JreUnusable || result.PreviousVersion != "" {
		t.Errorf("result = %+v, want the upgrade kept and the runtime not reported damaged", result)
	}
	assertContent(t, filepath.Join(base, "jre", "jre", "marker.txt"), "nested21")
	assertContent(t, filepath.Join(base, "lib", "_launcher.jar"), "launcher")
}

func TestMigrate_RerunAfterSwapWithNestedJava21_DoesNotSwapAgain(t *testing.T) {
	// A re-run before the first start: the JRE is already swapped (nested),
	// jre21_temp/ is gone, .artifacts/ is still there.
	base := t.TempDir()
	writeJre(t, filepath.Join(base, "jre", "jre"), "21.0.3", "nested21")
	writeJre(t, filepath.Join(base, "jre11"), "11.0.20", "jre11")
	mustWrite(t, filepath.Join(base, ".artifacts", "_launcher.jar"), "launcher")
	mustWrite(t, filepath.Join(base, ".artifacts", "run.bat"), java21RunBat)
	// no jre21.zip: a nested Java 21 must not be treated as needing extraction

	if err := Migrate(base); err != nil {
		t.Fatalf("Migrate: %v", err)
	}
	assertContent(t, filepath.Join(base, "jre", "jre", "marker.txt"), "nested21")
	assertContent(t, filepath.Join(base, "jre11", "marker.txt"), "jre11")
	assertContent(t, filepath.Join(base, "lib", "_launcher.jar"), "launcher")
}
