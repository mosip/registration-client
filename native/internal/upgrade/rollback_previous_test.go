// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package upgrade

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

// Tests for restoring the PREVIOUS application (lib/ + ./MANIFEST.MF) from the
// old updater's backup, so that after rollback run.bat starts the pre-1.3.0
// client instead of _launcher.jar re-running the migration.

const (
	oldManifest      = "Manifest-Version: 1.2.0.2\r\n\r\nName: registration-client-1.2.0.2.jar\r\nContent-Type: abc\r\n"
	newManifest      = "Manifest-Version: 1.3.0\r\n\r\nName: _launcher.jar\r\nContent-Type: def\r\n"
	java21RunBat     = "start jre\\bin\\javaw --add-modules=javafx.controls,javafx.fxml -cp lib/* io.mosip.registration.controller.Initialization\r\n"
	java11RunBat     = "start jre\\bin\\javaw -cp lib/*;/* io.mosip.registration.controller.Initialization\r\n"
	defaultBackupRel = "BackUp/1.2.0.2_2026-11-20 10-15-30.123Z"
)

// stageMigratedAppRoot builds the state of the issue's reproduction: the
// 1.2.0.2 -> 1.3.0 migration finished ("JRE migration complete") and the
// operator has not started the application yet.
//   - jre/ is Java 21, jre11/ the Java 11 backup
//   - lib/ holds only _launcher.jar (migration.exe step 4); .TEMP/ the 1.3.0 jars
//   - ./MANIFEST.MF + .sig are 1.3.0; .UNKNOWN_JARS lists the 1.2.0.2 jars
//   - run.bat is the Java 21 script, run.bat_jre11 the 1.2.0.2 one
//   - BackUp/1.2.0.2_<date>/ is what the 1.2.0.2 updater backed up
func stageMigratedAppRoot(t *testing.T) string {
	t.Helper()
	base := t.TempDir()
	writeJre(t, filepath.Join(base, "jre"), "21.0.3", "jre21")
	writeJre(t, filepath.Join(base, "jre11"), "11.0.20", "jre11")
	mustWrite(t, filepath.Join(base, "lib", "_launcher.jar"), "launcher")
	mustWrite(t, filepath.Join(base, ".TEMP", "registration-client-1.3.0.jar"), "rc130")
	mustWrite(t, filepath.Join(base, ".TEMP", "MANIFEST.MF"), "Manifest-Version: 1.3.0\n")
	mustWrite(t, filepath.Join(base, "MANIFEST.MF"), newManifest)
	mustWrite(t, filepath.Join(base, "MANIFEST.MF.sig"), "sig130")
	mustWrite(t, filepath.Join(base, ".UNKNOWN_JARS"), "registration-client-1.2.0.2.jar\nregistration-services-1.2.0.2.jar")
	mustWrite(t, filepath.Join(base, "run.bat"), java21RunBat)
	mustWrite(t, filepath.Join(base, "run.bat_jre11"), java11RunBat)
	mustWrite(t, filepath.Join(base, ".artifacts", "run.bat"), java21RunBat)
	mustWrite(t, filepath.Join(base, ".artifacts", "jre21.zip"), "zip")
	stageBackup(t, filepath.Join(base, filepath.FromSlash(defaultBackupRel)), oldManifest)
	return base
}

// stageBackup writes a pre-1.3.0 backup folder as the old updater does.
func stageBackup(t *testing.T, dir, manifest string) {
	t.Helper()
	mustWrite(t, filepath.Join(dir, "MANIFEST.MF"), manifest)
	mustWrite(t, filepath.Join(dir, "lib", "registration-client-1.2.0.2.jar"), "rc1202")
	mustWrite(t, filepath.Join(dir, "lib", "registration-services-1.2.0.2.jar"), "rs1202")
	mustWrite(t, filepath.Join(dir, "lib", "logback.xml"), "<configuration/>")
	mustWrite(t, filepath.Join(dir, "lib", "props", "nested.properties"), "a=b")
	mustWrite(t, filepath.Join(dir, "db", "reg", "seg0.dat"), "db")
}

func assertPreviousVersionRestored(t *testing.T, base string) {
	t.Helper()
	assertContent(t, filepath.Join(base, "jre", "marker.txt"), "jre11")
	if got := detectMajor(base); got != 11 {
		t.Errorf("jre/ major = %d, want 11", got)
	}
	// lib/ is exactly the 1.2.0.2 lib: no _launcher.jar, nothing from 1.3.0.
	assertContent(t, filepath.Join(base, "lib", "registration-client-1.2.0.2.jar"), "rc1202")
	assertContent(t, filepath.Join(base, "lib", "registration-services-1.2.0.2.jar"), "rs1202")
	assertContent(t, filepath.Join(base, "lib", "logback.xml"), "<configuration/>")
	assertContent(t, filepath.Join(base, "lib", "props", "nested.properties"), "a=b")
	assertAbsent(t, filepath.Join(base, "lib", "_launcher.jar"))
	assertAbsent(t, filepath.Join(base, "lib.rollback"))
	// The previous manifest is back, so the launcher is not what starts and
	// the 1.2.0.2 softwareUpdateHandler offers the upgrade again.
	assertContent(t, filepath.Join(base, "MANIFEST.MF"), oldManifest)
	assertAbsent(t, filepath.Join(base, "MANIFEST.MF.sig"))
	// The 1.2.0.2 run.bat would otherwise delete the restored jars on start.
	assertAbsent(t, filepath.Join(base, ".UNKNOWN_JARS"))
	assertContent(t, filepath.Join(base, "run.bat"), java11RunBat)
	if entries, _ := os.ReadDir(filepath.Join(base, ".TEMP")); len(entries) != 0 {
		t.Errorf(".TEMP/ not emptied: %d entries", len(entries))
	}
	assertAbsent(t, filepath.Join(base, ".artifacts"))
	assertAbsent(t, filepath.Join(base, "jre11"))
	// The backup itself is left in place for the next upgrade attempt.
	assertContent(t, filepath.Join(base, filepath.FromSlash(defaultBackupRel), "lib", "registration-client-1.2.0.2.jar"), "rc1202")
}

func detectMajor(base string) int {
	b, err := os.ReadFile(filepath.Join(base, "jre", "release"))
	if err != nil {
		return 0
	}
	switch string(b) {
	case "JAVA_VERSION=\"11.0.20\"\n":
		return 11
	case "JAVA_VERSION=\"21.0.3\"\n":
		return 21
	}
	return 0
}

// The issue's reproduction (design P8): rollback.exe after a successful
// migration, before the first restart, must bring back the 1.2.0.2 client.
func TestRollback_AfterSuccessfulMigration_RestoresPreviousVersion(t *testing.T) {
	base := stageMigratedAppRoot(t)

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	if result.PreviousVersion != "1.2.0.2" || result.BackupMissing {
		t.Errorf("result = %+v, want PreviousVersion=1.2.0.2", result)
	}
	assertPreviousVersionRestored(t, base)
}

func TestRollback_PreviousVersionRestore_Idempotent(t *testing.T) {
	base := stageMigratedAppRoot(t)
	if _, err := Rollback(base); err != nil {
		t.Fatalf("first Rollback: %v", err)
	}
	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("second Rollback: %v", err)
	}
	if result.PreviousVersion != "1.2.0.2" {
		t.Errorf("second run PreviousVersion = %q, want 1.2.0.2", result.PreviousVersion)
	}
	assertPreviousVersionRestored(t, base)
}

// A re-run after a rollback that died part-way through (lib/ swapped in, but
// ./MANIFEST.MF still 1.3.0 and a stale staging folder left) completes it.
func TestRollback_ResumesInterruptedPreviousVersionRestore(t *testing.T) {
	base := stageMigratedAppRoot(t)
	if _, err := Rollback(base); err != nil {
		t.Fatal(err)
	}
	mustWrite(t, filepath.Join(base, "MANIFEST.MF"), newManifest)
	mustWrite(t, filepath.Join(base, "lib.rollback", "half.jar"), "x")
	mustWrite(t, filepath.Join(base, "lib", "_launcher.jar"), "launcher")

	if _, err := Rollback(base); err != nil {
		t.Fatalf("resumed Rollback: %v", err)
	}
	assertPreviousVersionRestored(t, base)
	assertAbsent(t, filepath.Join(base, "lib", "half.jar"))
}

// Automatic rollback (N5 / Scenario 1): migration.exe failed after backing up
// jre/ but before promoting the new one. The previous version comes back too.
func TestRollback_AutoRollbackMidMigration_RestoresPreviousVersion(t *testing.T) {
	base := stageMigratedAppRoot(t)
	if err := os.RemoveAll(filepath.Join(base, "jre")); err != nil {
		t.Fatal(err)
	}
	mustDirWith(t, filepath.Join(base, "jre21_temp"), "release", "JAVA_VERSION=\"21.0.3\"\n")
	mustDirWith(t, filepath.Join(base, "jre21_temp.partial"), "x", "y")

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	if result.PreviousVersion != "1.2.0.2" {
		t.Errorf("PreviousVersion = %q", result.PreviousVersion)
	}
	assertPreviousVersionRestored(t, base)
	assertAbsent(t, filepath.Join(base, "jre21_temp"))
	assertAbsent(t, filepath.Join(base, "jre21_temp.partial"))
}

// N12 variant: migration failed before jre/ was backed up (jre/ still Java 11,
// no jre11/). The JRE is left alone but the previous version is restored.
func TestRollback_NoJre11Backup_StillOnJava11_RestoresPreviousVersion(t *testing.T) {
	base := stageMigratedAppRoot(t)
	if err := os.RemoveAll(filepath.Join(base, "jre")); err != nil {
		t.Fatal(err)
	}
	if err := os.Rename(filepath.Join(base, "jre11"), filepath.Join(base, "jre")); err != nil {
		t.Fatal(err)
	}

	if _, err := Rollback(base); err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	assertPreviousVersionRestored(t, base)
}

func TestRollback_RunBatBackupMissing_WritesJava11RunBat(t *testing.T) {
	base := stageMigratedAppRoot(t)
	if err := os.Remove(filepath.Join(base, "run.bat_jre11")); err != nil {
		t.Fatal(err)
	}

	if _, err := Rollback(base); err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	assertContent(t, filepath.Join(base, "run.bat"), legacyRunBat)
}

// Detected by content alone too: the staged .artifacts/run.bat is gone (a
// re-run), but the app-root script still carries the Java 21 flags.
func TestRollback_RunBatBackupMissing_DetectsJava21ScriptByFlags(t *testing.T) {
	base := stageMigratedAppRoot(t)
	if err := os.Remove(filepath.Join(base, "run.bat_jre11")); err != nil {
		t.Fatal(err)
	}
	if err := os.RemoveAll(filepath.Join(base, ".artifacts")); err != nil {
		t.Fatal(err)
	}

	if _, err := Rollback(base); err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	assertContent(t, filepath.Join(base, "run.bat"), legacyRunBat)
}

// A run.bat that is already a Java 11 script (e.g. restored by an earlier run)
// is never overwritten.
func TestRollback_RunBatBackupMissing_KeepsJava11RunBat(t *testing.T) {
	base := stageMigratedAppRoot(t)
	if err := os.Remove(filepath.Join(base, "run.bat_jre11")); err != nil {
		t.Fatal(err)
	}
	mustWrite(t, filepath.Join(base, "run.bat"), java11RunBat)

	if _, err := Rollback(base); err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	assertContent(t, filepath.Join(base, "run.bat"), java11RunBat)
}

func TestLegacyRunBat_IsJava11Script(t *testing.T) {
	if isJava21RunBat(writeTemp(t, legacyRunBat), "") {
		t.Fatal("the pre-1.3.0 run.bat must not look like the Java 21 script")
	}
	for _, want := range []string{"\r\n", "del /q .UNKNOWN_JARS", "io.mosip.registration.controller.Initialization", "jre\\bin\\javaw"} {
		if !strings.Contains(legacyRunBat, want) {
			t.Errorf("legacy run.bat missing %q", want)
		}
	}
}

// No backup: the JRE is still rolled back, lib/ and ./MANIFEST.MF are left
// alone, and the caller is told the previous version could not be restored.
func TestRollback_NoPreviousBackup_ReportsBackupMissing(t *testing.T) {
	base := stageMigratedAppRoot(t)
	if err := os.RemoveAll(filepath.Join(base, "BackUp")); err != nil {
		t.Fatal(err)
	}

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	if !result.BackupMissing || result.PreviousVersion != "" {
		t.Errorf("result = %+v, want BackupMissing", result)
	}
	assertContent(t, filepath.Join(base, "jre", "marker.txt"), "jre11")
	assertContent(t, filepath.Join(base, "lib", "_launcher.jar"), "launcher")
	assertContent(t, filepath.Join(base, "MANIFEST.MF"), newManifest)
	assertContent(t, filepath.Join(base, "MANIFEST.MF.sig"), "sig130")
	assertContent(t, filepath.Join(base, "run.bat"), java11RunBat)
}

// jre/ is Java 21 and there is no jre11/ to restore: the previous application
// cannot run there, so lib/, run.bat and ./MANIFEST.MF stay as they are.
func TestRollback_StillOnJava21_LeavesApplicationAlone(t *testing.T) {
	base := stageMigratedAppRoot(t)
	if err := os.RemoveAll(filepath.Join(base, "jre11")); err != nil {
		t.Fatal(err)
	}
	if err := os.Remove(filepath.Join(base, "run.bat_jre11")); err != nil {
		t.Fatal(err)
	}

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	if result.BackupMissing || result.PreviousVersion != "" {
		t.Errorf("result = %+v, want nothing restored", result)
	}
	assertContent(t, filepath.Join(base, "jre", "marker.txt"), "jre21")
	assertContent(t, filepath.Join(base, "lib", "_launcher.jar"), "launcher")
	assertContent(t, filepath.Join(base, "MANIFEST.MF"), newManifest)
	assertContent(t, filepath.Join(base, "run.bat"), java21RunBat)
	assertContent(t, filepath.Join(base, ".UNKNOWN_JARS"),
		"registration-client-1.2.0.2.jar\nregistration-services-1.2.0.2.jar")
}

// Picks the newest usable backup and skips the unusable ones: a 1.3.0+ layout
// (has _launcher.jar), the empty lib/ a failed first 1.2.0.x backup leaves
// behind (design "Known issue"), and a folder with no MANIFEST.MF.
func TestFindPreviousBackup_PicksNewestUsable(t *testing.T) {
	base := t.TempDir()
	root := filepath.Join(base, "BackUp")
	stageBackup(t, filepath.Join(root, "1.2.0.1_2026-01-01 09-00-00.0Z"), "Manifest-Version: 1.2.0.1\n")
	stageBackup(t, filepath.Join(root, "1.2.0.2_2026-11-20 10-15-30.123Z"), oldManifest)

	launcherLayout := filepath.Join(root, "1.3.0_2026-11-25 08-00-00.0Z")
	stageBackup(t, launcherLayout, newManifest)
	mustWrite(t, filepath.Join(launcherLayout, "lib", "_launcher.jar"), "launcher")

	emptyLib := filepath.Join(root, "1.2.0.2_2026-11-26 08-00-00.0Z")
	mustWrite(t, filepath.Join(emptyLib, "MANIFEST.MF"), oldManifest)
	if err := os.MkdirAll(filepath.Join(emptyLib, "lib"), 0o755); err != nil {
		t.Fatal(err)
	}
	noManifest := filepath.Join(root, "1.2.0.2_2026-11-27 08-00-00.0Z")
	mustWrite(t, filepath.Join(noManifest, "lib", "a.jar"), "a")
	mustWrite(t, filepath.Join(root, "stray-file.txt"), "x")

	b, err := findPreviousBackup(base)
	if err != nil {
		t.Fatal(err)
	}
	if b == nil {
		t.Fatal("no backup found")
	}
	if b.version != "1.2.0.2" || filepath.Base(b.dir) != "1.2.0.2_2026-11-20 10-15-30.123Z" {
		t.Errorf("picked %s (version %s)", b.dir, b.version)
	}
}

func TestFindPreviousBackup_TiesBrokenByModTime(t *testing.T) {
	base := t.TempDir()
	older := filepath.Join(base, "BackUp", "old")
	newer := filepath.Join(base, "BackUp", "new")
	stageBackup(t, older, oldManifest)
	stageBackup(t, newer, oldManifest)
	past := time.Now().Add(-time.Hour)
	if err := os.Chtimes(older, past, past); err != nil {
		t.Fatal(err)
	}

	b, err := findPreviousBackup(base)
	if err != nil || b == nil {
		t.Fatalf("findPreviousBackup = %v, %v", b, err)
	}
	if b.dir != newer {
		t.Errorf("picked %s, want %s", b.dir, newer)
	}
}

// mosip.reg.rollback.path from an app-root mosip-application.properties wins
// over the configure.sh default.
func TestRollback_HonoursConfiguredBackupPath(t *testing.T) {
	base := stageMigratedAppRoot(t)
	if err := os.RemoveAll(filepath.Join(base, "BackUp")); err != nil {
		t.Fatal(err)
	}
	custom := filepath.Join(t.TempDir(), "backups")
	stageBackup(t, filepath.Join(custom, "1.2.0.2_2026-11-20 10-15-30.123Z"), oldManifest)
	mustWrite(t, filepath.Join(base, "mosip-application.properties"),
		"# comment\nenvironment=PRODUCTION\nmosip.reg.rollback.path = "+filepath.ToSlash(custom)+"\n")

	result, err := Rollback(base)
	if err != nil {
		t.Fatalf("Rollback: %v", err)
	}
	if result.PreviousVersion != "1.2.0.2" {
		t.Fatalf("result = %+v", result)
	}
	assertContent(t, filepath.Join(base, "lib", "registration-client-1.2.0.2.jar"), "rc1202")
	assertContent(t, filepath.Join(base, "MANIFEST.MF"), oldManifest)
}

func TestManifestVersion(t *testing.T) {
	cases := map[string]string{
		"Manifest-Version: 1.2.0.2\n":                                           "1.2.0.2",
		string(rune(0xFEFF)) + "Manifest-Version: 1.2.0.1\r\nCreated-By: x\r\n": "1.2.0.1",
		"Created-By: x\nManifest-Version:1.3.0\n":                               "1.3.0",
		"\nManifest-Version: 1.0\n":                                             "",
		"Name: a.jar\n":                                                         "",
	}
	for content, want := range cases {
		got, ok := manifestVersion(writeTemp(t, content))
		if got != want || ok != (want != "") {
			t.Errorf("manifestVersion(%q) = %q, %v; want %q", content, got, ok, want)
		}
	}
	if _, ok := manifestVersion(filepath.Join(t.TempDir(), "absent")); ok {
		t.Error("absent manifest reported a version")
	}
}

func writeTemp(t *testing.T, content string) string {
	t.Helper()
	p := filepath.Join(t.TempDir(), "f")
	mustWrite(t, p, content)
	return p
}
