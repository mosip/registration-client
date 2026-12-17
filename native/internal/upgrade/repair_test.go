// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package upgrade

import (
	"errors"
	"path/filepath"
	"strings"
	"testing"

	"github.com/mosip/registration-client/native/internal/jre"
)

// wrapManifestLine wraps a manifest header the way java.util.jar.Manifest
// does: at most 72 bytes per line, continuation lines start with one space.
func wrapManifestLine(line string) string {
	var b strings.Builder
	for first := true; len(line) > 0; first = false {
		width := 72
		if !first {
			width = 71
			b.WriteString(" ")
		}
		if len(line) < width {
			width = len(line)
		}
		b.WriteString(line[:width] + "\r\n")
		line = line[width:]
	}
	return b.String()
}

// writeRootManifest writes a 1.3.0 root manifest listing jre21.zip with the
// hash of zipPath (upper-case, as ManifestCreator writes it).
func writeRootManifest(t *testing.T, base, javaVersion, zipPath string) {
	t.Helper()
	sum, err := sha256File(zipPath)
	if err != nil {
		t.Fatal(err)
	}
	content := "Manifest-Version: 1.3.0\r\n"
	if javaVersion != "" {
		content += "Java-Version: " + javaVersion + "\r\n"
	}
	content += "\r\nName: jre21.zip\r\n" + wrapManifestLine("Content-Type: "+strings.ToUpper(sum)) +
		"\r\nName: run.bat\r\n" + wrapManifestLine("Content-Type: "+strings.Repeat("A", 64)) + "\r\n"
	mustWrite(t, filepath.Join(base, "MANIFEST.MF"), content)
}

// stageRepairAppRoot builds a client that has started (.startup-verified)
// whose jre/ is damaged, with the launcher's verified jre21.zip in .artifacts/
// laid out as configure.sh builds it (the runtime under a top-level jre/).
func stageRepairAppRoot(t *testing.T) string {
	t.Helper()
	base := t.TempDir()
	mustWrite(t, filepath.Join(base, "jre", "bin", "javaw.exe"), "damaged") // no release file
	mustWrite(t, filepath.Join(base, "lib", "_launcher.jar"), "launcher")
	mustWrite(t, filepath.Join(base, "lib", "registration-client-1.3.0.jar"), "rc130")
	mustWrite(t, filepath.Join(base, "db", "reg", "seg0.dat"), "db130")
	mustWrite(t, filepath.Join(base, "run.bat"), java21RunBat)
	mustWrite(t, filepath.Join(base, startupVerifiedFile), "1.3.0")
	writeJre(t, filepath.Join(base, "jre11"), "11.0.20", "jre11")
	zipPath := filepath.Join(base, ".artifacts", "jre21.zip")
	makeZip(t, zipPath, map[string]string{
		"jre/release":        "JAVA_VERSION=\"21.0.3\"\n",
		"jre/marker.txt":     "fresh21",
		"jre/bin/javaw.exe":  "javaw21",
		"jre/lib/modules":    "modules21",
		"jre/conf/net.props": "x",
	})
	writeRootManifest(t, base, "21.0.3", zipPath)
	return base
}

func assertOnlyJreChanged(t *testing.T, base string) {
	t.Helper()
	assertContent(t, filepath.Join(base, "lib", "_launcher.jar"), "launcher")
	assertContent(t, filepath.Join(base, "lib", "registration-client-1.3.0.jar"), "rc130")
	assertContent(t, filepath.Join(base, "db", "reg", "seg0.dat"), "db130")
	assertContent(t, filepath.Join(base, "run.bat"), java21RunBat)
	assertContent(t, filepath.Join(base, startupVerifiedFile), "1.3.0")
	assertContent(t, filepath.Join(base, "jre11", "marker.txt"), "jre11")
}

func TestRepairJre_ReplacesDamagedJreWithJava21AndKeepsEverythingElse(t *testing.T) {
	base := stageRepairAppRoot(t)

	result, err := RepairJre(base)
	if err != nil {
		t.Fatalf("RepairJre: %v", err)
	}
	if !result.Repaired || result.RequiredMajor != 21 || result.PreviousMajor != 0 {
		t.Errorf("result = %+v, want repaired 0 -> 21", result)
	}
	// Promoted as extracted, like Migrate: the runtime is under jre/jre/ until
	// run.bat flattens it; nothing of the damaged runtime is left in jre/.
	assertContent(t, filepath.Join(base, "jre", "jre", "marker.txt"), "fresh21")
	assertContent(t, filepath.Join(base, "jre", "jre", "bin", "javaw.exe"), "javaw21")
	assertAbsent(t, filepath.Join(base, "jre", "bin"))
	if got := jre.DetectMajor(filepath.Join(base, "jre")); got != 21 {
		t.Errorf("jre/ major = %d, want 21", got)
	}
	assertAbsent(t, filepath.Join(base, "jre.broken"))
	assertAbsent(t, filepath.Join(base, "jre21_temp"))
	assertAbsent(t, filepath.Join(base, "jre21_temp.partial"))
	assertOnlyJreChanged(t, base)
}

func TestRepairJre_OtherJavaVersionIsReplaced(t *testing.T) {
	base := stageRepairAppRoot(t)
	if err := removeAll(filepath.Join(base, "jre")); err != nil {
		t.Fatal(err)
	}
	writeJre(t, filepath.Join(base, "jre"), "17.0.9", "jre17")

	result, err := RepairJre(base)
	if err != nil {
		t.Fatalf("RepairJre: %v", err)
	}
	if result.PreviousMajor != 17 || !result.Repaired {
		t.Errorf("result = %+v, want repaired from 17", result)
	}
	assertContent(t, filepath.Join(base, "jre", "jre", "marker.txt"), "fresh21")
}

func TestRepairJre_MissingJreIsPutInPlace(t *testing.T) {
	base := stageRepairAppRoot(t)
	if err := removeAll(filepath.Join(base, "jre")); err != nil {
		t.Fatal(err)
	}

	if _, err := RepairJre(base); err != nil {
		t.Fatalf("RepairJre: %v", err)
	}
	assertContent(t, filepath.Join(base, "jre", "jre", "marker.txt"), "fresh21")
	assertOnlyJreChanged(t, base)
}

func TestRepairJre_HealthyJre_NothingToRepair(t *testing.T) {
	base := stageRepairAppRoot(t)
	if err := removeAll(filepath.Join(base, "jre")); err != nil {
		t.Fatal(err)
	}
	writeJre(t, filepath.Join(base, "jre"), "21.0.3", "installed21")

	result, err := RepairJre(base)
	if !errors.Is(err, ErrNothingToRepair) {
		t.Fatalf("RepairJre err = %v, want ErrNothingToRepair", err)
	}
	if result.Repaired {
		t.Error("Repaired = true, want false")
	}
	assertContent(t, filepath.Join(base, "jre", "marker.txt"), "installed21")
	assertAbsent(t, filepath.Join(base, "jre21_temp.partial"))
}

func TestRepairJre_NestedJava21AwaitingRunBatFlatten_NothingToRepair(t *testing.T) {
	// Right after a migration jre/ is jre/jre/... until run.bat flattens it;
	// that is a healthy Java 21, not a damaged runtime.
	base := stageRepairAppRoot(t)
	if err := removeAll(filepath.Join(base, "jre")); err != nil {
		t.Fatal(err)
	}
	writeJre(t, filepath.Join(base, "jre", "jre"), "21.0.3", "nested21")

	if _, err := RepairJre(base); !errors.Is(err, ErrNothingToRepair) {
		t.Fatalf("RepairJre err = %v, want ErrNothingToRepair", err)
	}
	assertContent(t, filepath.Join(base, "jre", "jre", "marker.txt"), "nested21")
}

func TestRepairJre_MissingZip_ChangesNothing(t *testing.T) {
	base := stageRepairAppRoot(t)
	if err := removeAll(filepath.Join(base, ".artifacts")); err != nil {
		t.Fatal(err)
	}

	if _, err := RepairJre(base); !errors.Is(err, ErrRepairInputMissing) {
		t.Fatalf("RepairJre err = %v, want ErrRepairInputMissing", err)
	}
	assertContent(t, filepath.Join(base, "jre", "bin", "javaw.exe"), "damaged")
	assertOnlyJreChanged(t, base)
}

func TestRepairJre_TamperedZip_ChangesNothing(t *testing.T) {
	base := stageRepairAppRoot(t)
	makeZip(t, filepath.Join(base, ".artifacts", "jre21.zip"), map[string]string{
		"jre/release": "JAVA_VERSION=\"21.0.3\"\n",
		"jre/evil":    "x",
	})

	_, err := RepairJre(base)
	if !errors.Is(err, ErrRepairInputMissing) || !strings.Contains(err.Error(), "hash") {
		t.Fatalf("RepairJre err = %v, want a hash mismatch", err)
	}
	assertContent(t, filepath.Join(base, "jre", "bin", "javaw.exe"), "damaged")
	assertAbsent(t, filepath.Join(base, "jre21_temp.partial"))
}

func TestRepairJre_ZipNotListedInManifest_ChangesNothing(t *testing.T) {
	base := stageRepairAppRoot(t)
	mustWrite(t, filepath.Join(base, "MANIFEST.MF"), "Manifest-Version: 1.3.0\r\nJava-Version: 21.0.3\r\n\r\n")

	if _, err := RepairJre(base); !errors.Is(err, ErrRepairInputMissing) {
		t.Fatalf("RepairJre err = %v, want ErrRepairInputMissing", err)
	}
	assertContent(t, filepath.Join(base, "jre", "bin", "javaw.exe"), "damaged")
}

func TestRepairJre_ZipWithWrongJavaVersion_RestoresNothingAndKeepsJre(t *testing.T) {
	base := stageRepairAppRoot(t)
	zipPath := filepath.Join(base, ".artifacts", "jre21.zip")
	makeZip(t, zipPath, map[string]string{"jre/release": "JAVA_VERSION=\"17.0.9\"\n"})
	writeRootManifest(t, base, "21.0.3", zipPath)

	_, err := RepairJre(base)
	if err == nil || errors.Is(err, ErrRepairInputMissing) || !strings.Contains(err.Error(), "Java 17") {
		t.Fatalf("RepairJre err = %v, want a wrong-version failure", err)
	}
	assertContent(t, filepath.Join(base, "jre", "bin", "javaw.exe"), "damaged")
	assertAbsent(t, filepath.Join(base, "jre21_temp.partial"))
	assertAbsent(t, filepath.Join(base, "jre.broken"))
}

func TestRepairJre_NoJavaVersionAttribute_DefaultsTo21(t *testing.T) {
	base := stageRepairAppRoot(t)
	writeRootManifest(t, base, "", filepath.Join(base, ".artifacts", "jre21.zip"))

	result, err := RepairJre(base)
	if err != nil {
		t.Fatalf("RepairJre: %v", err)
	}
	if result.RequiredMajor != 21 {
		t.Errorf("RequiredMajor = %d, want 21", result.RequiredMajor)
	}
}

func TestRepairJre_StaleWorkFoldersAreReplaced(t *testing.T) {
	base := stageRepairAppRoot(t)
	writeJre(t, filepath.Join(base, "jre21_temp"), "21.0.1", "stale-temp")
	mustWrite(t, filepath.Join(base, "jre21_temp.partial", "half"), "x")
	mustWrite(t, filepath.Join(base, "jre.broken", "old"), "x")

	if _, err := RepairJre(base); err != nil {
		t.Fatalf("RepairJre: %v", err)
	}
	assertContent(t, filepath.Join(base, "jre", "jre", "marker.txt"), "fresh21")
	assertAbsent(t, filepath.Join(base, "jre21_temp"))
	assertAbsent(t, filepath.Join(base, "jre21_temp.partial"))
	assertAbsent(t, filepath.Join(base, "jre.broken"))
}

func TestManifestEntryAttribute_JoinsWrappedLines(t *testing.T) {
	base := t.TempDir()
	zipPath := filepath.Join(base, "jre21.zip")
	makeZip(t, zipPath, map[string]string{"jre/release": "JAVA_VERSION=\"21\"\n"})
	writeRootManifest(t, base, "21", zipPath)
	sum, _ := sha256File(zipPath)

	got, ok := manifestEntryAttribute(filepath.Join(base, "MANIFEST.MF"), "jre21.zip", "Content-Type")
	if !ok || !strings.EqualFold(got, sum) {
		t.Errorf("manifestEntryAttribute = (%q, %t), want the full 64-char hash %q", got, ok, sum)
	}
	if _, ok := manifestEntryAttribute(filepath.Join(base, "MANIFEST.MF"), "missing.bin", "Content-Type"); ok {
		t.Error("found an attribute for an entry that is not listed")
	}
}
