// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package jre

import (
	"os"
	"path/filepath"
	"testing"
)

func TestDetectMajor(t *testing.T) {
	cases := []struct {
		name    string
		release string
		want    int
	}{
		{"java11", `JAVA_VERSION="11.0.20"`, 11},
		{"java21", `JAVA_VERSION="21.0.1"`, 21},
		{"legacy8", `JAVA_VERSION="1.8.0_392"`, 8},
		// A UTF-8 BOM on the first line must not defeat detection (regression:
		// release files re-saved by PowerShell/editors gain a leading U+FEFF,
		// which previously degraded detection to 0).
		{"bom", "\uFEFF" + `JAVA_VERSION="11.0.20"`, 11},
		{"noVersionLine", "IMPLEMENTOR=\"Eclipse\"\n", 0},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			dir := t.TempDir()
			if err := os.WriteFile(filepath.Join(dir, "release"), []byte(tc.release+"\n"), 0o644); err != nil {
				t.Fatalf("write release: %v", err)
			}
			if got := DetectMajor(dir); got != tc.want {
				t.Errorf("DetectMajor = %d, want %d", got, tc.want)
			}
		})
	}
}

func TestDetectMajor_MissingReleaseFile(t *testing.T) {
	if got := DetectMajor(t.TempDir()); got != 0 {
		t.Errorf("DetectMajor with no release file = %d, want 0", got)
	}
}

// jre21.zip holds the runtime under a top-level jre/, so after the swap it is
// at jre/jre/ until run.bat flattens it; DetectMajor must still read it.
func TestDetectMajor_NestedRuntimeAwaitingFlatten(t *testing.T) {
	dir := t.TempDir()
	if err := os.MkdirAll(filepath.Join(dir, "jre"), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(dir, "jre", "release"), []byte("JAVA_VERSION=\"21.0.3\"\n"), 0o644); err != nil {
		t.Fatal(err)
	}
	if got := DetectMajor(dir); got != 21 {
		t.Errorf("DetectMajor(nested) = %d, want 21", got)
	}
	// A top-level release file wins over a nested one.
	if err := os.WriteFile(filepath.Join(dir, "release"), []byte("JAVA_VERSION=\"17.0.9\"\n"), 0o644); err != nil {
		t.Fatal(err)
	}
	if got := DetectMajor(dir); got != 17 {
		t.Errorf("DetectMajor(top-level + nested) = %d, want 17", got)
	}
}
