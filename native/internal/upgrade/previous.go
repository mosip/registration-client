// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package upgrade

import (
	"bufio"
	"bytes"
	"fmt"
	"io/fs"
	"log"
	"os"
	"path/filepath"
	"sort"
	"strings"

	"github.com/mosip/registration-client/native/internal/fsops"
	"github.com/mosip/registration-client/native/internal/jre"
)

// Helpers rollback.exe uses to put the PREVIOUS (pre-1.3.0, Java 11) application
// back in place, not just the previous JRE.
//
// Why this is needed: by the time rollback can run, the pre-1.3.0 jars are no
// longer in lib/. The old (<1.3.0) updater lists them in .UNKNOWN_JARS and the
// old run.bat deletes them on the restart that hands over to _launcher.jar, and
// migration.exe step 4 empties lib/ again. Restoring only jre/ and run.bat then
// leaves lib/ holding _launcher.jar alone: run.bat starts the launcher, which
// sees ./MANIFEST.MF = 1.3.0 with no lib/MANIFEST.MF on Java 11 and re-runs the
// whole migration — the operator never gets back to the old version.
//
// The only surviving copy of the old jars is the backup the old updater wrote
// before it downloaded anything: <mosip.reg.rollback.path>/<version>_<timestamp>/
// with lib/, db/ and MANIFEST.MF (and bin/, which rollback does not need).
// Rollback restores db/ with lib/ so the two match; it runs only while the
// upgraded client has not started (see refuseIfStarted).

const (
	// defaultBackupDir is the value configure.sh writes for mosip.reg.rollback.path.
	defaultBackupDir   = "BackUp"
	rollbackPathKey    = "mosip.reg.rollback.path"
	appPropertiesFile  = "mosip-application.properties"
	manifestVersionKey = "Manifest-Version"
	// javaVersionKey is the main attribute naming the runtime a build ships
	// (ManifestCreator.JAVA_VERSION, 1.3.0+). Absent before 1.3.0: Java 11.
	javaVersionKey     = "Java-Version"
	launcherJar        = "_launcher.jar"
	unknownJarsFile    = ".UNKNOWN_JARS"
	dbDir              = "db"
	restoreStageSuffix = ".rollback"
)

// legacyRunBat is the run.bat the pre-1.3.0 (Java 11) releases ship — the one
// configure.sh generated for 1.2.0.x — with CRLF line endings for cmd.exe. It is
// written only when run.bat_jre11 is missing and the app-root run.bat is the
// Java 21 one, which cannot start a Java 11 JRE (it passes --add-modules for
// JavaFX modules the Java 11 JRE does not have). One line is added over the
// original: it deletes .UNKNOWN_JARS after applying it. The original keeps the
// list, so after a retried upgrade it would keep deleting the restored jars on
// every start.
var legacyRunBat = strings.Join([]string{
	`@echo off`,
	`if exist jre\jre (`,
	`xcopy /s /k /y /q jre\jre jre && rmdir /s /q jre\jre`,
	`)`,
	`if exist .UNKNOWN_JARS (`,
	`FOR /F "tokens=* delims=" %%x in (.UNKNOWN_JARS) DO DEL /Q lib\%%x`,
	`del /q .UNKNOWN_JARS`,
	`)`,
	`if exist .TEMP (`,
	`echo Starting Registration Client after Upgrade`,
	`xcopy /f/k/y/v/q .TEMP lib && rmdir /s /q .TEMP && start jre\bin\javaw -Xmx2048m -Xms2048m -Dfile.encoding=UTF-8 -cp lib/*;/* io.mosip.registration.controller.Initialization > startup.log 2>&1`,
	`) else (`,
	`echo Starting Registration Client`,
	`start jre\bin\javaw -Xmx2048m -Xms2048m -Dfile.encoding=UTF-8 -cp lib/*;/* io.mosip.registration.controller.Initialization > startup.log 2>&1`,
	`)`,
	``,
}, "\r\n")

// previousBackup is a usable backup of the pre-1.3.0 installation.
type previousBackup struct {
	dir      string // the <version>_<timestamp> folder
	version  string // Manifest-Version of its MANIFEST.MF
	lib      string // <dir>/lib
	manifest string // <dir>/MANIFEST.MF
	db       string // <dir>/db (may be absent in a hand-made backup)
}

// backupRoot resolves the folder the old updater writes its backups into:
// mosip.reg.rollback.path from an app-root mosip-application.properties when
// one is present (an operator override), otherwise the configure.sh default
// "BackUp". A relative value is relative to the app root, which is the working
// directory the client runs from.
func backupRoot(base string) string {
	dir := defaultBackupDir
	if v, ok := readProperty(filepath.Join(base, appPropertiesFile), rollbackPathKey); ok && v != "" {
		dir = v
	}
	if filepath.IsAbs(dir) {
		return dir
	}
	return filepath.Join(base, dir)
}

// findPreviousBackup returns the newest backup that can bring back a runnable
// pre-1.3.0 application: a MANIFEST.MF with a version, and a lib/ holding at
// least one jar and no _launcher.jar.
//
// Candidates are not filtered by comparing against the current ./MANIFEST.MF:
// rollback restores that file from the backup, so a re-run after a partial
// rollback must still select the same backup. The _launcher.jar test is what
// excludes a 1.3.0+ layout, which cannot run on the Java 11 JRE being restored.
func findPreviousBackup(base string) (*previousBackup, error) {
	root := backupRoot(base)
	entries, err := os.ReadDir(root)
	if err != nil {
		if os.IsNotExist(err) {
			return nil, nil
		}
		return nil, fmt.Errorf("read backup folder %s: %w", root, err)
	}

	type candidate struct {
		previousBackup
		stamp string
		mtime int64
	}
	var found []candidate
	for _, e := range entries {
		if !e.IsDir() {
			continue
		}
		dir := filepath.Join(root, e.Name())
		b := previousBackup{
			dir:      dir,
			lib:      filepath.Join(dir, "lib"),
			manifest: filepath.Join(dir, "MANIFEST.MF"),
			db:       filepath.Join(dir, dbDir),
		}
		version, ok := manifestVersion(b.manifest)
		if !ok {
			log.Printf("ignoring backup %s: no readable MANIFEST.MF version", dir)
			continue
		}
		b.version = version
		// A backup that declares its runtime must declare Java 11: anything else
		// (a 1.3.0+ backup) cannot run on the Java 11 JRE being restored.
		if major, declared := manifestJavaMajor(b.manifest); declared && major != java11 {
			log.Printf("ignoring backup %s (version %s): it declares %s %d, not %d", dir, version,
				javaVersionKey, major, java11)
			continue
		}
		if fsops.Exists(filepath.Join(b.lib, launcherJar)) {
			log.Printf("ignoring backup %s (version %s): it is a 1.3.0+ layout (has %s)", dir, version, launcherJar)
			continue
		}
		if !hasJar(b.lib) {
			log.Printf("ignoring backup %s (version %s): lib/ holds no jars", dir, version)
			continue
		}
		c := candidate{previousBackup: b}
		// The old updater names folders <version>_<java.sql.Timestamp>Z, which
		// sorts chronologically as text; the folder mtime breaks ties.
		if i := strings.Index(e.Name(), "_"); i >= 0 {
			c.stamp = e.Name()[i+1:]
		}
		if fi, err := e.Info(); err == nil {
			c.mtime = fi.ModTime().UnixNano()
		}
		found = append(found, c)
	}
	if len(found) == 0 {
		return nil, nil
	}
	sort.SliceStable(found, func(i, j int) bool {
		if found[i].stamp != found[j].stamp {
			return found[i].stamp > found[j].stamp
		}
		return found[i].mtime > found[j].mtime
	})
	b := found[0].previousBackup
	return &b, nil
}

// restoreDir replaces target (lib/ or db/) with a copy of the backup's folder.
// The copy is built in a staging sibling (<target>.rollback) and swapped in only
// once complete, so a failure part-way through never leaves target half-written.
// A re-run discards a stale staging folder and starts again.
func restoreDir(backupDir, target string) error {
	name := filepath.Base(target)
	staging := target + restoreStageSuffix
	if err := fsops.RemoveAll(staging); err != nil {
		return fmt.Errorf("clear stale %s: %w", filepath.Base(staging), err)
	}
	if err := copyDir(backupDir, staging); err != nil {
		return fmt.Errorf("copy backup %s/: %w", name, err)
	}
	if err := fsops.MoveDir(staging, target); err != nil {
		return fmt.Errorf("swap restored %s/ into place: %w", name, err)
	}
	return nil
}

// copyDir copies the regular files and directories under src into dst. Other
// entries (symlinks, devices) are skipped: a backup only ever holds plain files.
func copyDir(src, dst string) error {
	return filepath.WalkDir(src, func(path string, d fs.DirEntry, err error) error {
		if err != nil {
			return err
		}
		rel, err := filepath.Rel(src, path)
		if err != nil {
			return err
		}
		target := filepath.Join(dst, rel)
		switch {
		case d.IsDir():
			return os.MkdirAll(target, 0o755)
		case d.Type().IsRegular():
			return fsops.CopyFile(path, target)
		default:
			log.Printf("skipping non-regular backup entry %s", path)
			return nil
		}
	})
}

// isJava21RunBat reports whether runBat is the 1.3.0+ (Java 21) launcher
// script: identical to the copy staged in .artifacts/, or carrying the
// --add-modules flag only the Java 21 script passes.
func isJava21RunBat(runBat, stagedRunBat string) bool {
	content, err := os.ReadFile(runBat)
	if err != nil {
		return false
	}
	if staged, err := os.ReadFile(stagedRunBat); err == nil && bytes.Equal(content, staged) {
		return true
	}
	return bytes.Contains(content, []byte("--add-modules"))
}

// hasJar reports whether dir directly contains at least one .jar file.
func hasJar(dir string) bool {
	entries, err := os.ReadDir(dir)
	if err != nil {
		return false
	}
	for _, e := range entries {
		if !e.IsDir() && strings.EqualFold(filepath.Ext(e.Name()), ".jar") {
			return true
		}
	}
	return false
}

// manifestVersion reads the Manifest-Version from a JAR-style manifest's main
// section (the lines before the first blank line).
func manifestVersion(path string) (string, bool) {
	return manifestMainAttribute(path, manifestVersionKey)
}

// manifestJavaMajor returns the major version named by the Java-Version main
// attribute of the manifest at path, and whether the attribute is present.
// A present but unparseable value yields (0, true).
func manifestJavaMajor(path string) (int, bool) {
	value, ok := manifestMainAttribute(path, javaVersionKey)
	if !ok {
		return 0, false
	}
	return jre.ParseMajor(value), true
}

// manifestMainAttribute returns the value of a main-section attribute of the
// manifest at path, and whether it is present and non-empty.
func manifestMainAttribute(path, key string) (string, bool) {
	f, err := os.Open(path)
	if err != nil {
		return "", false
	}
	defer func() { _ = f.Close() }()
	scanner := bufio.NewScanner(f)
	first := true
	for scanner.Scan() {
		line := strings.TrimRight(scanner.Text(), "\r")
		if first {
			line = strings.TrimPrefix(line, string(rune(0xFEFF)))
			first = false
		}
		if strings.TrimSpace(line) == "" {
			break
		}
		if k, v, ok := strings.Cut(line, ":"); ok && strings.TrimSpace(k) == key {
			if v = strings.TrimSpace(v); v != "" {
				return v, true
			}
		}
	}
	return "", false
}

// readProperty returns key's value from a Java .properties file. It handles the
// forms configure.sh writes (key=value, key: value, # comments); escapes and
// continuation lines are not needed for a folder path.
func readProperty(path, key string) (string, bool) {
	f, err := os.Open(path)
	if err != nil {
		return "", false
	}
	defer func() { _ = f.Close() }()
	scanner := bufio.NewScanner(f)
	for scanner.Scan() {
		line := strings.TrimSpace(scanner.Text())
		if line == "" || strings.HasPrefix(line, "#") || strings.HasPrefix(line, "!") {
			continue
		}
		i := strings.IndexAny(line, "=:")
		if i < 0 {
			continue
		}
		if strings.TrimSpace(line[:i]) == key {
			return strings.TrimSpace(line[i+1:]), true
		}
	}
	return "", false
}
