/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.registration.launcher;

import io.mosip.registration.launcher.common.LauncherLog;
import io.mosip.registration.launcher.common.ManifestVerifier;
import io.mosip.registration.launcher.common.OperatorAlertListener;
import io.mosip.registration.launcher.common.ResumableDownloader;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.Manifest;

import static io.mosip.registration.launcher.MigrationArtifacts.DIR_ARTIFACTS;
import static io.mosip.registration.launcher.MigrationArtifacts.DIR_TEMP_RESTORE;
import static io.mosip.registration.launcher.MigrationArtifacts.FILE_RUN_BAT;

/**
 * Case A for the files in the application root (#807 AC11): on a normal startup, each root file listed
 * in the signature-verified {@code ./MANIFEST.MF} is checked against its hash. A failing file is
 * re-downloaded, verified and staged in {@code .TEMP.restore/}; the operator is asked to restart, and the
 * launcher places it in the application root on that restart ({@link #applyPending}). If it cannot be
 * restored (for example, the client is offline) the launcher aborts startup. It is staged rather
 * than replaced at once because the failing {@code run.bat} may be the script that started this launch. A
 * missing file is placed in the application root straight away, so {@code run.bat} is there to restart with.
 * <p>
 * Only {@code run.bat} lives in the application root: {@code logback.xml} and the jars are in
 * {@code lib/} and are covered by {@code lib/MANIFEST.MF} (checked by {@code ClientPreLoader}), and the
 * other root-manifest entries are migration artifacts held in {@code .artifacts/}. Staging uses
 * {@code .TEMP.restore/} rather than {@code .TEMP/}, because {@code run.bat} copies {@code .TEMP/*} into
 * {@code lib/}.
 */
public final class RootFileRestorer {

    private static final LauncherLog LOGGER = LauncherLog.get(RootFileRestorer.class);

    /** Root-manifest entries that live in the application root. */
    static final String[] ROOT_FILES = {FILE_RUN_BAT};

    private RootFileRestorer() {
        // utility class
    }

    /**
     * Places root files staged by an earlier start. A staged file is used only if it still matches the
     * verified root manifest; one that does not is discarded (and {@link #findFailing} catches the root
     * file again).
     *
     * @return the files placed in the application root
     */
    public static List<String> applyPending(File root, Manifest verifiedRootManifest) {
        List<String> placed = new ArrayList<>();
        File staging = new File(root, DIR_TEMP_RESTORE);
        for (String name : ROOT_FILES) {
            File staged = new File(staging, name);
            if (!staged.isFile()) {
                continue;
            }
            try {
                if (ManifestVerifier.hasEntry(verifiedRootManifest, name)
                        && ManifestVerifier.fileMatches(verifiedRootManifest, name, staged)) {
                    Files.copy(staged.toPath(), new File(root, name).toPath(), StandardCopyOption.REPLACE_EXISTING);
                    placed.add(name);
                    LOGGER.info("Placed restored {} in the application root", name);
                } else {
                    LOGGER.warn("Discarding staged {}: it does not match the root manifest", name);
                }
            } catch (IOException e) {
                LOGGER.error("Could not place restored " + name, e);
                continue;
            }
            if (!staged.delete()) {
                LOGGER.warn("Could not delete staged {}", staged);
            }
        }
        return placed;
    }

    /**
     * @return the root files listed in the verified root manifest that are missing or fail their hash
     */
    public static List<String> findFailing(File root, Manifest verifiedRootManifest) throws IOException {
        List<String> failing = new ArrayList<>();
        for (String name : ROOT_FILES) {
            if (!ManifestVerifier.hasEntry(verifiedRootManifest, name)) {
                continue; // nothing to check it against (e.g. a development build)
            }
            File file = new File(root, name);
            if (!file.isFile() || !ManifestVerifier.fileMatches(verifiedRootManifest, name, file)) {
                failing.add(name);
            }
        }
        return failing;
    }

    /**
     * Describes the failing root files for an operator message, e.g. {@code "run.bat is corrupt (integrity
     * check failed)"} or {@code "run.bat is missing"}. Call it before {@link #stage}, which places a
     * missing file that it restores.
     */
    public static String describe(File root, List<String> failing) {
        List<String> parts = new ArrayList<>();
        for (String name : failing) {
            parts.add(new File(root, name).isFile()
                    ? name + " is corrupt (integrity check failed)"
                    : name + " is missing");
        }
        return String.join("; ", parts);
    }

    /**
     * Restores each failing root file into {@code .TEMP.restore/}, verified against the root manifest.
     * A verified copy already in {@code .artifacts/} (from a downloaded upgrade) is used without a
     * download; otherwise the file is fetched from {@code rootArtifactBaseUrl}.
     *
     * @throws IOException if a file cannot be downloaded or the download still fails its hash
     */
    public static void stage(File root, Manifest verifiedRootManifest, List<String> failing,
                             String rootArtifactBaseUrl, int connectTimeout, int readTimeout,
                             OperatorAlertListener alerts) throws IOException {
        File staging = new File(root, DIR_TEMP_RESTORE);
        Files.createDirectories(staging.toPath());
        for (String name : failing) {
            String message = new File(root, name).isFile()
                    ? name + " integrity check failed. Restoring from server..."
                    : name + " is missing. Restoring from server...";
            LOGGER.warn(message);
            if (alerts != null) {
                alerts.onAlert(message);
            }
            File staged = new File(staging, name);
            File downloaded = new File(new File(root, DIR_ARTIFACTS), name);
            if (!downloaded.isFile() || !ManifestVerifier.fileMatches(verifiedRootManifest, name, downloaded)) {
                ResumableDownloader.download(rootArtifactBaseUrl + name, staging.getPath(), name,
                        connectTimeout, readTimeout);
                downloaded = staged;
            }
            if (!ManifestVerifier.fileMatches(verifiedRootManifest, name, downloaded)) {
                Files.deleteIfExists(staged.toPath());
                throw new IOException("Restored " + name + " still fails its root-manifest hash");
            }
            File target = new File(root, name);
            if (!target.exists()) {
                // Nothing to protect: a missing file is not the script that started this launch, so place it
                // now. Staging it would leave the operator without run.bat, the only way to start again and
                // reach applyPending.
                Files.copy(downloaded.toPath(), target.toPath());
                Files.deleteIfExists(staged.toPath());
                LOGGER.info("Restored missing {} into the application root", name);
                continue;
            }
            if (!downloaded.equals(staged)) {
                Files.copy(downloaded.toPath(), staged.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            LOGGER.info("Restored {} into {}; it is placed on the next start", name, staging);
        }
    }
}
