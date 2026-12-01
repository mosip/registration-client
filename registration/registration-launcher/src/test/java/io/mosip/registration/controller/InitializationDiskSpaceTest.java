/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.registration.controller;

import org.junit.Test;

import java.io.IOException;
import java.nio.file.FileSystemException;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Picks the "insufficient disk space" operator message (design N8) only for a full disk. */
public class InitializationDiskSpaceTest {

    @Test
    public void downloaderPreCheckIsOutOfDiskSpace() {
        assertTrue(Initialization.isOutOfDiskSpace(new IOException(
                "Not enough space available to download. Required: 10 bytes, Available: 1 bytes")));
    }

    @Test
    public void windowsAndLinuxDiskFullErrorsAreOutOfDiskSpace() {
        assertTrue(Initialization.isOutOfDiskSpace(
                new FileSystemException("jre21_temp\\lib\\modules: There is not enough space on the disk")));
        assertTrue(Initialization.isOutOfDiskSpace(new IOException("No space left on device")));
    }

    @Test
    public void diskFullAsCauseIsOutOfDiskSpace() {
        assertTrue(Initialization.isOutOfDiskSpace(
                new IOException("unzip failed", new IOException("There is not enough space on the disk"))));
    }

    @Test
    public void otherErrorsAreNotOutOfDiskSpace() {
        assertFalse(Initialization.isOutOfDiskSpace(new IOException("Connection timed out")));
        assertFalse(Initialization.isOutOfDiskSpace(new IOException((String) null)));
        assertFalse(Initialization.isOutOfDiskSpace(null));
    }
}
