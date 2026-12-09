/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.registration.launcher;

import io.mosip.registration.launcher.common.LauncherLog;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static io.mosip.registration.launcher.MigrationArtifacts.FILE_MIGRATION_EXE;

/**
 * Launches the native {@code migration.exe} that performs the JRE 11 -> 21 swap.
 * <p>
 * The swap deletes/replaces {@code jre/}, whose {@code javaw.exe}/{@code jvm.dll} the running JVM
 * holds open — so the launcher must start {@code migration.exe} as a <b>detached</b> process and then
 * exit the JVM immediately (see {@code Initialization.handleJreMigration}). {@code migration.exe}
 * shows its own progress/result dialogs and, on failure, invokes {@code rollback.exe}.
 * <p>
 * The binary is placed at the application root and integrity-checked against the signature-verified
 * root manifest by {@link JreMigrationStager} before this runs; this class only starts the
 * already-verified binary, by absolute path, so nothing external can substitute it.
 */
public final class MigrationLauncher {

    private static final LauncherLog LOGGER = LauncherLog.get(MigrationLauncher.class);

    /** Tells migration.exe which process to wait for (native/internal/procwait). */
    static final String WAIT_PID_FLAG = "--wait-pid";

    /** Seam so the process launch can be exercised in tests without spawning a real process. */
    @FunctionalInterface
    interface Starter {
        void start(ProcessBuilder pb) throws IOException;
    }

    private MigrationLauncher() {
        // utility class
    }

    /**
     * Starts {@code migration.exe} from {@code appRoot} as a detached process. The caller MUST
     * {@code System.exit(0)} right after so the JVM releases {@code jre/bin/*} for the swap.
     *
     * @param appRoot the application root (also the process working directory)
     * @throws IOException if {@code migration.exe} is missing or cannot be started
     */
    public static void launch(File appRoot) throws IOException {
        launch(appRoot, ProcessBuilder::start);
    }

    static void launch(File appRoot, Starter starter) throws IOException {
        launchDetached(appRoot, FILE_MIGRATION_EXE, "cannot start the JRE migration", starter);
    }

    /**
     * Starts {@code exeName} from {@code appRoot} as a detached process, passing this JVM's PID with
     * {@link #WAIT_PID_FLAG} so the exe waits for the JVM to release {@code jre/} and
     * {@code lib/_launcher.jar}. Shared by {@code migration.exe} and {@code rollback.exe}; the caller
     * must have verified the binary and must exit the JVM right after.
     *
     * @param purpose   what the exe is for, used in the error message when it is missing
     * @param extraArgs arguments passed before {@code --wait-pid}, e.g. {@code --repair-jre}
     * @throws IOException if the exe is missing or cannot be started
     */
    static void launchDetached(File appRoot, String exeName, String purpose, Starter starter, String... extraArgs)
            throws IOException {
        File exe = new File(appRoot, exeName);
        if (!exe.isFile()) {
            throw new IOException(exe.getName() + " not found at the application root ("
                    + exe.getPath() + ") — " + purpose);
        }
        // Absolute path (not a bare name resolved against PATH) so nothing on PATH can be run instead.
        // Pass our PID: exiting is not instant, and until this JVM has fully terminated Windows keeps
        // jre/ and lib/_launcher.jar locked, so the exe waits for it before touching either.
        List<String> command = new ArrayList<>();
        command.add(exe.getAbsolutePath());
        command.addAll(Arrays.asList(extraArgs));
        command.add(WAIT_PID_FLAG);
        command.add(Long.toString(ProcessHandle.current().pid()));
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(appRoot);
        // The exes are windowsgui binaries that show their own dialogs; discard any stray stream
        // output rather than piping it into unread buffers we abandon at JVM exit.
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        // Do NOT waitFor: the process must outlive this JVM. On Windows a child started here keeps
        // running after the parent exits, so the exe proceeds once the JVM releases jre/.
        starter.start(pb);
        LOGGER.info("Launched {} — exiting so the JVM releases jre/", exe.getName());
    }
}
