/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.registration.launcher;

import io.mosip.registration.launcher.common.DownloadProgressListener;
import io.mosip.registration.launcher.common.LauncherLog;
import io.mosip.registration.launcher.common.ManifestVerifier;
import io.mosip.registration.launcher.common.ResumableDownloader;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.jar.Manifest;

import static io.mosip.registration.launcher.MigrationArtifacts.DIR_ARTIFACTS;
import static io.mosip.registration.launcher.MigrationArtifacts.DIR_TEMP_RESTORE;

/**
 * Obtains a root-manifest artifact ({@code rollback.exe}, {@code migration.exe}, {@code jre21.zip}) that
 * matches its hash in the signature-verified {@code ./MANIFEST.MF}, for the recovery paths that run after
 * the step 6 cleanup has removed {@code .artifacts/} and the exes. A local copy is used when it matches;
 * otherwise the file is downloaded from the upgrade server into {@code .TEMP.restore/} (resumable: an
 * interrupted download keeps its {@code .part} file there), verified, and only then put in place. An
 * unverified file is never placed, so nothing that does not match the signed manifest is ever run.
 */
final class VerifiedArtifacts {

    private static final LauncherLog LOGGER = LauncherLog.get(VerifiedArtifacts.class);

    private VerifiedArtifacts() {
        // utility class
    }

    /**
     * Makes sure {@code <root>/<name>} matches the verified root manifest, copying it from {@code .artifacts/}
     * or downloading it when needed.
     *
     * @param baseUrl the upgrade server's artifact folder, or {@code null} to use local copies only
     * @return the verified file in the application root
     * @throws IOException if the manifest does not list it, or no matching copy can be obtained
     */
    static File ensureInRoot(File root, Manifest verifiedRootManifest, String name, String baseUrl,
                             int connectTimeout, int readTimeout) throws IOException {
        requireListed(verifiedRootManifest, name);
        File target = new File(root, name);
        if (matches(verifiedRootManifest, name, target)) {
            LOGGER.info("{} in the application root matches the root manifest", name);
            return target;
        }
        if (target.exists()) {
            LOGGER.warn("{} in the application root fails its root-manifest hash", name);
        }
        File artifact = new File(new File(root, DIR_ARTIFACTS), name);
        if (matches(verifiedRootManifest, name, artifact)) {
            place(verifiedRootManifest, name, artifact, target);
            LOGGER.info("Copied the verified {} from {} to the application root", name, DIR_ARTIFACTS);
            return target;
        }
        File staged = download(root, verifiedRootManifest, name, baseUrl, connectTimeout, readTimeout, null);
        try {
            place(verifiedRootManifest, name, staged, target);
            LOGGER.info("Restored {} from the upgrade server", name);
            return target;
        } finally {
            Files.deleteIfExists(staged.toPath());
        }
    }

    /**
     * Makes sure {@code .artifacts/<name>} matches the verified root manifest, downloading it when needed.
     *
     * @param baseUrl  the upgrade server's artifact folder, or {@code null} to use the local copy only
     * @param progress download progress, may be {@code null}
     * @return the verified file in {@code .artifacts/}
     * @throws IOException if the manifest does not list it, or no matching copy can be obtained
     */
    static File ensureInArtifacts(File root, Manifest verifiedRootManifest, String name, String baseUrl,
                                  int connectTimeout, int readTimeout, DownloadProgressListener progress)
            throws IOException {
        requireListed(verifiedRootManifest, name);
        File artifacts = new File(root, DIR_ARTIFACTS);
        File target = new File(artifacts, name);
        if (matches(verifiedRootManifest, name, target)) {
            LOGGER.info("{}/{} matches the root manifest", DIR_ARTIFACTS, name);
            return target;
        }
        File staged = download(root, verifiedRootManifest, name, baseUrl, connectTimeout, readTimeout, progress);
        Files.createDirectories(artifacts.toPath());
        // Move, not copy: jre21.zip is ~200 MB, and both folders are on the same volume.
        Files.move(staged.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        if (!matches(verifiedRootManifest, name, target)) {
            Files.deleteIfExists(target.toPath());
            throw new IOException(DIR_ARTIFACTS + "/" + name + " fails its root-manifest hash after it was moved");
        }
        LOGGER.info("Downloaded and verified {}/{}", DIR_ARTIFACTS, name);
        return target;
    }

    /** Downloads {@code name} into {@code .TEMP.restore/} and verifies it; deletes it if it does not match. */
    private static File download(File root, Manifest verifiedRootManifest, String name, String baseUrl,
                                 int connectTimeout, int readTimeout, DownloadProgressListener progress)
            throws IOException {
        if (baseUrl == null) {
            throw new IOException("no verified copy of " + name + " was found and the upgrade server is not configured");
        }
        File staging = new File(root, DIR_TEMP_RESTORE);
        Files.createDirectories(staging.toPath());
        LOGGER.info("Downloading {} from the upgrade server", name);
        ResumableDownloader.download(baseUrl + name, staging.getPath(), name, connectTimeout, readTimeout, progress);
        File staged = new File(staging, name);
        if (!matches(verifiedRootManifest, name, staged)) {
            Files.deleteIfExists(staged.toPath());
            throw new IOException("the " + name + " downloaded from the server fails its root-manifest hash");
        }
        return staged;
    }

    private static void requireListed(Manifest verifiedRootManifest, String name) throws IOException {
        if (!ManifestVerifier.hasEntry(verifiedRootManifest, name)) {
            // Fail closed: with no hash to check against, an unknown file would be run or installed.
            throw new IOException(name + " is not listed in MANIFEST.MF, so it cannot be verified");
        }
    }

    private static boolean matches(Manifest verifiedRootManifest, String name, File file) throws IOException {
        return file.isFile() && ManifestVerifier.fileMatches(verifiedRootManifest, name, file);
    }

    /** Copies a verified {@code source} over {@code target}, then re-checks the copy that will be used. */
    private static void place(Manifest verifiedRootManifest, String name, File source, File target)
            throws IOException {
        Files.copy(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        if (!matches(verifiedRootManifest, name, target)) {
            throw new IOException(name + " in the application root still fails its root-manifest hash after it "
                    + "was replaced");
        }
    }
}
