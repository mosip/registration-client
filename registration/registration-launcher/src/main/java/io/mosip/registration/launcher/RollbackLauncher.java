/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.registration.launcher;

import java.io.File;
import java.io.IOException;
import java.util.jar.Manifest;

import static io.mosip.registration.launcher.MigrationArtifacts.FILE_ROLLBACK_EXE;

/**
 * Automatic recovery when the JRE in the application root cannot be identified (design Scenario 3, N7):
 * the JRE is neither Java 11 nor Java 21 or later, or its version cannot be read — for example after the
 * operator force-killed {@code migration.exe} mid-swap. The launcher tells the operator
 * <i>"Critical error detected. Attempting recovery..."</i> and starts {@code rollback.exe}, which restores
 * {@code jre11/} and the previous application and shows its own result dialog.
 * <p>
 * The binary that runs must be the one the signature-verified {@code ./MANIFEST.MF} approves, so it is
 * checked against that manifest first. The copy in the application root is used if it matches; otherwise
 * the verified copy in {@code .artifacts/}; otherwise it is downloaded from the upgrade server into
 * {@code .TEMP.restore/}, verified, and copied into the application root.
 */
public final class RollbackLauncher {

    private RollbackLauncher() {
        // utility class
    }

    /**
     * Verifies (restoring if needed) {@code rollback.exe} and starts it detached. The caller MUST
     * {@code System.exit} right after so the JVM releases {@code jre/} and {@code lib/} for the rollback.
     *
     * @param rootArtifactBaseUrl where to download {@code rollback.exe} from if no verified local copy
     *                            exists; {@code null} to use local copies only
     * @throws IOException if no verified {@code rollback.exe} can be obtained or it cannot be started
     */
    public static void launch(File root, Manifest verifiedRootManifest, String rootArtifactBaseUrl,
                              int connectTimeout, int readTimeout) throws IOException {
        launch(root, verifiedRootManifest, rootArtifactBaseUrl, connectTimeout, readTimeout, ProcessBuilder::start);
    }

    static void launch(File root, Manifest verifiedRootManifest, String rootArtifactBaseUrl,
                       int connectTimeout, int readTimeout, MigrationLauncher.Starter starter) throws IOException {
        ensureVerified(root, verifiedRootManifest, rootArtifactBaseUrl, connectTimeout, readTimeout);
        MigrationLauncher.launchDetached(root, FILE_ROLLBACK_EXE, "cannot start the automatic recovery", starter);
    }

    /**
     * Makes sure {@code <root>/rollback.exe} matches the verified root manifest.
     *
     * @return the verified {@code rollback.exe} in the application root
     * @throws IOException if the manifest does not list it, or no matching copy can be obtained
     */
    static File ensureVerified(File root, Manifest verifiedRootManifest, String rootArtifactBaseUrl,
                               int connectTimeout, int readTimeout) throws IOException {
        return VerifiedArtifacts.ensureInRoot(root, verifiedRootManifest, FILE_ROLLBACK_EXE, rootArtifactBaseUrl,
                connectTimeout, readTimeout);
    }
}
