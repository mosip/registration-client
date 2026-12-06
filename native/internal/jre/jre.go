// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

// Package jre detects the feature version of a JRE from its release file, used
// by migration.exe to decide whether to back up the Java 11 JRE.
package jre

import (
	"bufio"
	"os"
	"path/filepath"
	"strconv"
	"strings"
)

// DetectMajor reads <jreDir>/release and returns the Java feature version
// (e.g. 11, 21), or 0 if it cannot be determined.
//
// When <jreDir>/release is missing it reads <jreDir>/jre/release instead.
// jre21.zip holds the runtime under a top-level jre/ folder (configure.sh zips
// the "jre" folder itself), so after the JRE swap the runtime sits at
// jre/jre/ until run.bat flattens it ("if exist jre\jre ...") on the next
// start. That layout is a complete runtime, not a missing one.
func DetectMajor(jreDir string) int {
	if major := readMajor(filepath.Join(jreDir, "release")); major != 0 {
		return major
	}
	return readMajor(filepath.Join(jreDir, "jre", "release"))
}

// readMajor parses JAVA_VERSION from a JDK/JRE release file; 0 when the file
// is missing or has no parseable JAVA_VERSION.
func readMajor(releaseFile string) int {
	f, err := os.Open(releaseFile)
	if err != nil {
		return 0
	}
	defer func() { _ = f.Close() }()

	scanner := bufio.NewScanner(f)
	for scanner.Scan() {
		// Tolerate a UTF-8 BOM on the first line: some editors/scripts re-save
		// the release file with a leading U+FEFF, which would otherwise defeat
		// the HasPrefix check and silently degrade detection to 0.
		line := strings.TrimPrefix(scanner.Text(), "\uFEFF")
		if strings.HasPrefix(line, "JAVA_VERSION=") {
			value := strings.Trim(strings.TrimPrefix(line, "JAVA_VERSION="), "\"")
			return parseMajor(value)
		}
	}
	return 0
}

// parseMajor maps a java.version string to its feature number:
// "11.0.20" -> 11, "21" -> 21, "1.8.0_392" -> 8.
// ParseMajor returns the major version of a Java version string such as
// "21.0.3", "11.0.20+8" or "1.8.0_292"; 0 when it cannot be parsed.
func ParseMajor(version string) int {
	return parseMajor(version)
}

func parseMajor(version string) int {
	version = strings.TrimSpace(version)
	if strings.HasPrefix(version, "1.") {
		parts := strings.Split(version, ".")
		if len(parts) >= 2 {
			if n, err := strconv.Atoi(parts[1]); err == nil {
				return n
			}
		}
		return 0
	}
	if idx := strings.IndexAny(version, ".+_-"); idx > 0 {
		version = version[:idx]
	}
	n, err := strconv.Atoi(version)
	if err != nil {
		return 0
	}
	return n
}
