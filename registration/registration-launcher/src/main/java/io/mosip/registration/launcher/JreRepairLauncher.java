/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.registration.launcher;

import io.mosip.registration.launcher.common.DownloadProgressListener;
import io.mosip.registration.launcher.common.LauncherLog;

import java.io.File;
import java.io.IOException;
import java.util.jar.Manifest;

import static io.mosip.registration.launcher.MigrationArtifacts.FILE_JRE21_ZIP;
import static io.mosip.registration.launcher.MigrationArtifacts.FILE_MIGRATION_EXE;
import static io.mosip.registration.launcher.MigrationArtifacts.FILE_STARTUP_VERIFIED;

/**
 * Automatic recovery when the JRE in the application root cannot be identified <b>after the client has
 * started</b> on this installation ({@code .startup-verified} exists). Rolling back is no longer safe then
 * (the client may have recorded data the previous version's database does not have), but {@code lib/} and
 * {@code db/} are fine: only the runtime needs replacing.
 * <p>
 * The launcher does the part that needs trust and the network: it puts {@code jre21.zip} in
 * {@code .artifacts/} and {@code migration.exe} in the application root, both checked against the
 * signature-verified root manifest (downloading them when needed; the step 6 cleanup removed both), then
 * starts {@code migration.exe --repair-jre --wait-pid <pid>} and exits. {@code migration.exe} replaces
 * {@code jre/} from the verified zip offline, touches nothing else, never rolls back, and shows its own
 * result dialog.
 */
public final class JreRepairLauncher {

    private static final LauncherLog LOGGER = LauncherLog.get(JreRepairLauncher.class);

    /** Selects migration.exe's JRE repair mode (native/cmd/migration). */
    static final String REPAIR_JRE_FLAG = "--repair-jre";

    private JreRepairLauncher() {
        // utility class
    }

    /** @return true when the client has started on this installation, so a JRE problem is repaired, not rolled back */
    public static boolean clientHasStarted(File root) {
        return new File(root, FILE_STARTUP_VERIFIED).exists();
    }

    /**
     * Puts a verified {@code jre21.zip} and {@code migration.exe} in place and starts the repair. The caller
     * MUST {@code System.exit} right after so the JVM releases {@code jre/} for the swap.
     *
     * @param rootArtifactBaseUrl where to download missing files from; {@code null} to use local copies only
     * @param progress            download progress for {@code jre21.zip}, may be {@code null}
     * @throws IOException if a verified file cannot be obtained or {@code migration.exe} cannot be started
     */
    public static void launch(File root, Manifest verifiedRootManifest, String rootArtifactBaseUrl,
                              int connectTimeout, int readTimeout, DownloadProgressListener progress)
            throws IOException {
        launch(root, verifiedRootManifest, rootArtifactBaseUrl, connectTimeout, readTimeout, progress,
                ProcessBuilder::start);
    }

    static void launch(File root, Manifest verifiedRootManifest, String rootArtifactBaseUrl, int connectTimeout,
                       int readTimeout, DownloadProgressListener progress, MigrationLauncher.Starter starter)
            throws IOException {
        VerifiedArtifacts.ensureInArtifacts(root, verifiedRootManifest, FILE_JRE21_ZIP, rootArtifactBaseUrl,
                connectTimeout, readTimeout, progress);
        VerifiedArtifacts.ensureInRoot(root, verifiedRootManifest, FILE_MIGRATION_EXE, rootArtifactBaseUrl,
                connectTimeout, readTimeout);
        LOGGER.info("Verified {} and {} — starting the JRE repair", FILE_JRE21_ZIP, FILE_MIGRATION_EXE);
        MigrationLauncher.launchDetached(root, FILE_MIGRATION_EXE, "cannot start the Java runtime repair", starter,
                REPAIR_JRE_FLAG);
    }
}
