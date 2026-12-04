/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.registration.update;

import io.mosip.kernel.core.logger.spi.Logger;
import io.mosip.registration.config.AppConfig;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

/**
 * Records that the client has started successfully on the installed version. {@code _launcher.jar}
 * removes the {@code jre11/} backup only once this marker names the version in {@code ./MANIFEST.MF},
 * so a migration whose first start fails keeps the backup. The file name is shared with
 * {@code MigrationArtifacts.FILE_STARTUP_VERIFIED} in the launcher, which cannot depend on this module.
 */
public final class StartupVerifiedMarker {

    private static final Logger LOGGER = AppConfig.getLogger(StartupVerifiedMarker.class);

    static final String FILE_NAME = ".startup-verified";
    private static final String MANIFEST_FILE = "MANIFEST.MF";

    private StartupVerifiedMarker() {
        // utility class
    }

    /**
     * Writes the version from {@code <appRoot>/MANIFEST.MF} to {@code <appRoot>/.startup-verified}.
     * Best-effort: a failure is logged and never affects the running client.
     *
     * @return true when the marker was written
     */
    public static boolean record(File appRoot) {
        File manifestFile = new File(appRoot, MANIFEST_FILE);
        if (!manifestFile.isFile()) {
            return false;
        }
        try (InputStream in = new FileInputStream(manifestFile)) {
            String version = new Manifest(in).getMainAttributes().getValue(Attributes.Name.MANIFEST_VERSION);
            if (version == null || version.trim().isEmpty()) {
                return false;
            }
            Files.write(new File(appRoot, FILE_NAME).toPath(), version.trim().getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not record the successful startup: {}", e.getMessage());
            return false;
        }
    }
}
