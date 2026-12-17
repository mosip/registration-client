/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.registration.controller;

import io.mosip.registration.launcher.IntegrityRestoredException;
import io.mosip.registration.launcher.JreMigrationStager;
import io.mosip.registration.launcher.JreRepairLauncher;
import io.mosip.registration.launcher.JreVersionDetector;
import io.mosip.registration.launcher.LauncherConfig;
import io.mosip.registration.launcher.LauncherDialogs;
import io.mosip.registration.launcher.LibUpdateResult;
import io.mosip.registration.launcher.LibUpdater;
import io.mosip.registration.launcher.MigrationCleaner;
import io.mosip.registration.launcher.MigrationLauncher;
import io.mosip.registration.launcher.NormalStartup;
import io.mosip.registration.launcher.RollbackLauncher;
import io.mosip.registration.launcher.RootFileRestorer;
import io.mosip.registration.launcher.StartupAction;
import io.mosip.registration.launcher.StartupEvaluator;
import io.mosip.registration.launcher.common.LauncherLog;
import io.mosip.registration.launcher.common.ManifestVerifier;
import io.mosip.registration.launcher.common.ResumableDownloader;
import io.mosip.registration.launcher.common.SignatureVerifier;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.security.PublicKey;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.jar.Manifest;

/**
 * Entry point of {@code _launcher.jar} — the sole entry point of the Registration Client from 1.3.0
 * onwards (the {@code main()} in {@code registration-client.jar} is removed in T6).
 * <p>
 * Kept under the {@code io.mosip.registration.controller} package with the same FQN as the legacy
 * client entry point so the existing {@code run.bat} resolves it from {@code _launcher.jar} during
 * the {@code 1.2.0.2 -> 1.3.0} transition (classpath order: {@code _launcher.jar} sorts first).
 * <p>
 * <b>Constraint:</b> the migration code paths run under the Java 11 JRE and MUST NOT load any class
 * from {@code registration-client.jar} or other Java 21 jars. Normal startup (the Java 21 path) must
 * invoke {@code ClientApplication} reflectively, never via a compile-time import.
 */
public class Initialization {

    private static final LauncherLog LOGGER = LauncherLog.get(Initialization.class);

    private static final File ROOT_MANIFEST = new File("MANIFEST.MF");
    private static final File ROOT_SIGNATURE = new File("MANIFEST.MF.sig");
    private static final File LIB_MANIFEST = new File("lib/MANIFEST.MF");
    private static final File LIB_SIGNATURE = new File("lib/MANIFEST.MF.sig");
    private static final File TEMP_DIR = new File(".TEMP");
    private static final File APP_ROOT = new File(".");
    private static final File CONFIG_FILE = new File("mosip-application.properties");
    private static final String TRUSTED_CERT = "provider.pem";

    // 50s timeout for establishing the connection to the upgrade server.
    private static final int CONNECT_TIMEOUT = 50000;
    // 30s inactivity-between-bytes timeout (not a total cap); avoids hanging forever on a stalled connection.
    private static final int READ_TIMEOUT = 30000;
    // A detached SHA256withRSA signature is small (RSA-4096 -> 512 bytes); an empty file or anything
    // larger (e.g. an HTML error page) is a malformed signature — a Case C integrity failure.
    private static final long MAX_SIGNATURE_BYTES = 1024L;
    // Reported when java.version cannot be read or parsed: neither Java 11 nor 21+, so the evaluator
    // routes it to automatic recovery (rollback.exe) once the root manifest signature has been checked.
    static final int UNKNOWN_JRE = 0;

    // Each Case C repair is attempted at most ONCE per run. Both repair handlers re-enter handle() after
    // re-evaluating, so each can route into the other: guarding only against re-entering itself leaves
    // them free to recurse into each other — root sig missing -> download -> lib sig missing -> download
    // -> root sig missing again -> … — if something keeps removing the signatures as fast as they land
    // (an AV agent quarantining unrecognised binaries, a policy-reverted install directory). That ends in
    // StackOverflowError, an Error that main()'s catch (Exception) does not take, so the operator would
    // get a raw JVM crash instead of the abort dialog.
    private static final Set<StartupAction> ATTEMPTED_REPAIRS = EnumSet.noneOf(StartupAction.class);

    public static void main(String[] args) {
        // Start the log file before anything else can fail, so a startup abort is diagnosable from
        // launcher.log rather than a console that run.bat detaches and discards.
        LauncherLog.enableFileLogging();

        try {
            int jreMajor = detectJreMajor();
            LOGGER.info("_launcher.jar starting on JRE major version {}", jreMajor);

            PublicKey trustedKey = loadTrustedKey();
            StartupEvaluator.Evaluation evaluation = StartupEvaluator.evaluate(
                    ROOT_MANIFEST, ROOT_SIGNATURE, LIB_MANIFEST, LIB_SIGNATURE, trustedKey, jreMajor);
            handle(evaluation, jreMajor, args, trustedKey);
        } catch (Exception e) {
            LOGGER.error("Launcher startup failed", e);
            LauncherDialogs.error("Startup failed: " + e.getMessage());
            System.exit(1);
        }
    }

    private static void handle(StartupEvaluator.Evaluation evaluation, int jreMajor, String[] args,
                               PublicKey trustedKey) {
        switch (evaluation.action()) {
            case SIGNATURE_MISSING:
                handleSignatureMissing(jreMajor, args, trustedKey);
                break;
            case ABORT_INVALID_SIGNATURE:
                // Case B: do not re-download anything (possible MITM); inform operator and exit.
                LauncherDialogs.error("Security alert: MANIFEST.MF signature invalid. Startup aborted.");
                System.exit(1);
                break;
            case LIB_SIGNATURE_MISSING:
                handleLibSignatureMissing(evaluation, jreMajor, args, trustedKey);
                break;
            case ABORT_INVALID_LIB_SIGNATURE:
                // Case B for the lib manifest: the jars about to be loaded are measured against a
                // manifest that is not the one we signed — do not launch, do not re-download.
                LOGGER.error("lib/MANIFEST.MF signature is invalid — aborting startup");
                LauncherDialogs.error("Security alert: lib/MANIFEST.MF signature invalid. Startup aborted.");
                System.exit(1);
                break;
            case NORMAL_STARTUP:
                LOGGER.info("Versions match — starting normally (step 6)");
                try {
                    // Resolve (and initialize) the client classes BEFORE the migration artifacts are
                    // cleaned up, and catch the Errors that resolution can throw
                    // (ExceptionInInitializerError / NoClassDefFoundError are LinkageErrors, taken by
                    // neither a ReflectiveOperationException handler nor main()'s catch (Exception)).
                    // This covers a freshly-migrated lib/ that is missing registration-client.jar,
                    // JavaFX or the services jar behind ClientApplication's logger.
                    //
                    // It is NOT full "the app started" proof: ClientApplication's static state is only
                    // its LOGGER, while the integrity validation and the Spring context run in init(),
                    // i.e. inside start() below and therefore after this cleanup. A jar that is present
                    // but corrupt still fails with the rollback tooling gone. Closing that gap needs the
                    // client to signal a successful start (a marker cleaned on the next launch) rather
                    // than more work here — deferring cleanup until start() returns is not it, since a
                    // client that exits the JVM itself would never reach it.
                    NormalStartup.Launch launch = NormalStartup.prepare();
                    // Case A for root files (AC11): before cleanup, which removes .TEMP.restore/.
                    restoreRootFiles(evaluation.verifiedRootManifest());
                    MigrationCleaner.cleanup(APP_ROOT, new File(System.getProperty("java.home")), jreMajor,
                            ManifestVerifier.getVersion(evaluation.verifiedRootManifest()));
                    launch.start(args);
                } catch (ReflectiveOperationException | LinkageError e) {
                    LOGGER.error("Failed to launch ClientApplication", e);
                    LauncherDialogs.error("Failed to start the application: " + e.getMessage());
                    System.exit(1);
                }
                break;
            case MIGRATE_JRE:
                handleJreMigration(evaluation.verifiedRootManifest(), trustedKey);
                break;
            case UPDATE_LIB:
                handleLibUpdate(evaluation.verifiedRootManifest(), jreMajor, trustedKey);
                break;
            case ABORT_UNSUPPORTED_JRE:
                handleUnknownJre(evaluation.verifiedRootManifest(), jreMajor);
                break;
            case ABORT_CORRUPT_LIB_MANIFEST:
                // lib/MANIFEST.MF present but unreadable — refuse to silently migrate; ask for repair.
                LOGGER.error("lib/MANIFEST.MF is corrupt — aborting startup");
                LauncherDialogs.error("The client installation appears corrupt (lib/MANIFEST.MF). "
                        + "Please repair or reinstall the Registration Client.");
                System.exit(1);
                break;
            case ABORT_MISSING_ROOT_MANIFEST:
                // No ./MANIFEST.MF at all — nothing to verify or version-compare against. Say so
                // plainly instead of letting it surface as a signature problem.
                LOGGER.error("./MANIFEST.MF is missing — aborting startup");
                LauncherDialogs.error("The update manifest is missing (MANIFEST.MF). "
                        + "Please repair or reinstall the Registration Client.");
                System.exit(1);
                break;
            case ABORT_CORRUPT_ROOT_MANIFEST:
                // Signature-valid root MANIFEST.MF but no version — corrupt/mispackaged; do not proceed.
                LOGGER.error("./MANIFEST.MF is corrupt (no Manifest-Version) — aborting startup");
                LauncherDialogs.error("The update manifest appears corrupt (MANIFEST.MF). "
                        + "Please repair or reinstall the Registration Client.");
                System.exit(1);
                break;
            default:
                // Fail closed: a StartupAction added later without a case here must NOT silently fall
                // through to a normal exit(0) — abort visibly so the gap is caught, not shipped.
                LOGGER.error("Unhandled startup action: {} — aborting", evaluation.action());
                LauncherDialogs.error("Startup failed: unrecognized startup state (" + evaluation.action() + ").");
                System.exit(1);
                break;
        }
    }

    /**
     * Reads the major version of the running JRE. A {@code java.version} that cannot be read or parsed
     * means the JRE in the application root cannot be identified: it is reported as
     * {@link #UNKNOWN_JRE}, which the evaluator routes to {@link StartupAction#ABORT_UNSUPPORTED_JRE}
     * (automatic recovery) once the root manifest signature has been checked.
     */
    private static int detectJreMajor() {
        try {
            return JreVersionDetector.currentMajorVersion();
        } catch (IllegalArgumentException e) {
            LOGGER.error("Cannot identify the JRE in the application root (java.version={})",
                    System.getProperty("java.version"), e);
            return UNKNOWN_JRE;
        }
    }

    /**
     * The JRE in the application root cannot be identified (design Scenario 3, N7): it is neither Java 11
     * nor Java 21 or later, or its version cannot be read — typically after {@code migration.exe} was
     * killed mid-swap. Nothing can run safely on it, so tell the operator and start the recovery, which
     * shows its own result dialog:
     * <ul>
     *   <li>the client has not started on this installation yet ({@code .startup-verified} absent):
     *   {@code rollback.exe} restores the previous JRE and application ({@link RollbackLauncher});</li>
     *   <li>it has: {@code migration.exe --repair-jre} replaces only the runtime from a verified
     *   {@code jre21.zip}, keeping {@code lib/} and {@code db/} ({@link JreRepairLauncher}).</li>
     * </ul>
     * Every file it runs or installs is first checked against the signature-verified root manifest.
     */
    private static void handleUnknownJre(Manifest verifiedRootManifest, int jreMajor) {
        // Once the client has started on this installation, rolling back could lose the data it has
        // recorded (and rollback.exe refuses), while lib/ and db/ are fine: repair only the runtime.
        boolean repair = JreRepairLauncher.clientHasStarted(APP_ROOT);
        LOGGER.error("Cannot identify the JRE in the application root (major version {}, java.version={}) — "
                + "starting {}", jreMajor, System.getProperty("java.version"),
                repair ? "the Java runtime repair (migration.exe --repair-jre)" : "rollback.exe");
        LauncherDialogs.error("Critical error detected. Attempting recovery...");
        LauncherDialogs.ProgressHandle progress = LauncherDialogs.progress(repair
                ? "Downloading the Java runtime. Please wait…" : "Starting recovery. Please wait…");
        try {
            if (repair) {
                JreRepairLauncher.launch(APP_ROOT, verifiedRootManifest, recoveryBaseUrl(verifiedRootManifest),
                        CONNECT_TIMEOUT, READ_TIMEOUT, progress::update);
                LOGGER.info("migration.exe --repair-jre started — exiting so it can replace jre/");
            } else {
                RollbackLauncher.launch(APP_ROOT, verifiedRootManifest, recoveryBaseUrl(verifiedRootManifest),
                        CONNECT_TIMEOUT, READ_TIMEOUT);
                LOGGER.info("rollback.exe started — exiting so it can restore jre/ and lib/");
            }
            System.exit(0);
        } catch (Exception e) {
            progress.close();
            LOGGER.error("Could not start the automatic recovery", e);
            LauncherDialogs.error(isOutOfDiskSpace(e)
                    ? "Critical error detected, and the automatic recovery could not be started: there is not "
                    + "enough disk space. Please free up space and start the application again."
                    : "Critical error detected, and the automatic recovery could not be started: "
                    + reason(e) + ".\n\nConnect the client to the network and start the application again to "
                    + "retry the recovery. If the problem persists, reinstall the Registration Client.");
            System.exit(1);
        }
    }

    /**
     * Download location for the recovery files ({@code rollback.exe}, {@code migration.exe},
     * {@code jre21.zip}), or {@code null} when the upgrade server is not configured.
     */
    private static String recoveryBaseUrl(Manifest verifiedRootManifest) {
        try {
            LauncherConfig config = LauncherConfig.load(CONFIG_FILE);
            return config.rootArtifactBaseUrl(requireVersion(ManifestVerifier.getVersion(verifiedRootManifest)));
        } catch (Exception e) {
            LOGGER.warn("Upgrade server not available for the recovery files: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Case A for the application-root files (#807 AC11). Places a file restored on an earlier start, then
     * checks the root files against the signature-verified root manifest. A failing file is restored to
     * {@code .TEMP.restore/} and the operator asked to restart; the file is placed on that restart. If it
     * cannot be restored (for example, the client is offline), startup is aborted: the operator is told
     * that the file is corrupt or missing and that the client must be online to restore it.
     */
    private static void restoreRootFiles(Manifest verifiedRootManifest) {
        RootFileRestorer.applyPending(APP_ROOT, verifiedRootManifest);
        List<String> failing;
        try {
            failing = RootFileRestorer.findFailing(APP_ROOT, verifiedRootManifest);
        } catch (IOException e) {
            // Fail closed: a root file that cannot be checked is not known to be intact.
            LOGGER.error("Could not check the application root files", e);
            LauncherDialogs.error("The application files could not be checked against MANIFEST.MF: "
                    + reason(e) + ". Startup aborted.");
            System.exit(1);
            return;
        }
        if (failing.isEmpty()) {
            return;
        }
        // Describe the problem before staging: a missing file that is restored is placed at once.
        String problem = RootFileRestorer.describe(APP_ROOT, failing);
        LauncherDialogs.ProgressHandle progress = LauncherDialogs.progress("Checking the application files…");
        try {
            LauncherConfig config = LauncherConfig.load(CONFIG_FILE);
            String version = requireVersion(ManifestVerifier.getVersion(verifiedRootManifest));
            RootFileRestorer.stage(APP_ROOT, verifiedRootManifest, failing, config.rootArtifactBaseUrl(version),
                    CONNECT_TIMEOUT, READ_TIMEOUT, progress::message);
        } catch (Exception e) {
            progress.close();
            LOGGER.error("Could not restore {} from the upgrade server — aborting startup", failing, e);
            LauncherDialogs.error(rootFileUnrecoverableMessage(problem, reason(e)));
            System.exit(1);
            return;
        }
        progress.close();
        LauncherDialogs.info("Integrity restored. Please exit & restart the application manually.");
        System.exit(0);
    }

    /** Case C: download the missing root {@code MANIFEST.MF.sig}, then re-evaluate once. */
    private static void handleSignatureMissing(int jreMajor, String[] args, PublicKey trustedKey) {
        if (!ATTEMPTED_REPAIRS.add(StartupAction.SIGNATURE_MISSING)) {
            LOGGER.error("MANIFEST.MF.sig was already repaired once this run and is missing again — aborting");
            LauncherDialogs.error("Unable to obtain MANIFEST.MF signature. Startup aborted.");
            System.exit(1);
            return;
        }
        try {
            LauncherConfig config = LauncherConfig.load(CONFIG_FILE);
            // No verified manifest exists yet (the .sig is what's missing). Read the version from the
            // on-disk manifest only to build the download URL; if that manifest was tampered, the .sig
            // fetched for it will not verify on the re-evaluation below, so this read is safe.
            String version = requireVersion(ManifestVerifier.getVersion(ROOT_MANIFEST));
            LOGGER.info("Downloading missing MANIFEST.MF.sig for version {}", version);
            ResumableDownloader.download(config.rootManifestSigUrl(version),
                    APP_ROOT.getPath(), ROOT_SIGNATURE.getName(), CONNECT_TIMEOUT, READ_TIMEOUT);

            // Case C: a downloaded MANIFEST.MF.sig that fails its integrity check continues as Case B
            // (assume tamper/MITM; do not re-download). An empty body or an oversized one (e.g. an HTML
            // error page) is a clear integrity failure we can detect up front, so route it to the same
            // Case B security alert as the verification below rather than a softer message.
            long sigLength = ROOT_SIGNATURE.length();
            if (sigLength == 0L || sigLength > MAX_SIGNATURE_BYTES) {
                LOGGER.error("Downloaded MANIFEST.MF.sig is malformed (size {} bytes) — Case C integrity "
                        + "failure, aborting as Case B", sigLength);
                LauncherDialogs.error("Security alert: MANIFEST.MF signature invalid. Startup aborted.");
                System.exit(1);
                return;
            }

            StartupEvaluator.Evaluation evaluation = StartupEvaluator.evaluate(
                    ROOT_MANIFEST, ROOT_SIGNATURE, LIB_MANIFEST, LIB_SIGNATURE, trustedKey, jreMajor);
            if (evaluation.action() == StartupAction.SIGNATURE_MISSING) {
                LauncherDialogs.error("Unable to obtain MANIFEST.MF signature. Startup aborted.");
                System.exit(1);
            } else {
                handle(evaluation, jreMajor, args, trustedKey);
            }
        } catch (Exception e) {
            LOGGER.error("Failed to download/verify MANIFEST.MF.sig", e);
            LauncherDialogs.error("Failed to obtain MANIFEST.MF signature: " + e.getMessage());
            System.exit(1);
        }
    }

    /**
     * Case C for the lib manifest: download the missing {@code lib/MANIFEST.MF.sig}, then re-evaluate
     * once. Reached only when the versions match, so the version comes from the signature-verified root
     * manifest — the download URL is never derived from untrusted bytes. Aborting outright would be the
     * harsher option, but a signature that merely went missing is repairable from the server, and the
     * re-evaluation below still rejects a lib manifest the downloaded signature does not cover.
     */
    private static void handleLibSignatureMissing(StartupEvaluator.Evaluation evaluation, int jreMajor,
                                                  String[] args, PublicKey trustedKey) {
        if (!ATTEMPTED_REPAIRS.add(StartupAction.LIB_SIGNATURE_MISSING)) {
            LOGGER.error("lib/MANIFEST.MF.sig was already repaired once this run and is missing again — aborting");
            LauncherDialogs.error("Unable to obtain lib/MANIFEST.MF signature. Startup aborted.");
            System.exit(1);
            return;
        }
        try {
            LauncherConfig config = LauncherConfig.load(CONFIG_FILE);
            String version = requireVersion(ManifestVerifier.getVersion(evaluation.verifiedRootManifest()));
            LOGGER.info("Downloading missing lib/MANIFEST.MF.sig for version {}", version);
            ResumableDownloader.download(config.libManifestSigUrl(version),
                    LIB_SIGNATURE.getParent(), LIB_SIGNATURE.getName(), CONNECT_TIMEOUT, READ_TIMEOUT);

            // Same up-front malformed-body check as the root Case C: an empty or oversized response
            // (an HTML error page, say) is an integrity failure, not a softer "download" problem.
            long sigLength = LIB_SIGNATURE.length();
            if (sigLength == 0L || sigLength > MAX_SIGNATURE_BYTES) {
                LOGGER.error("Downloaded lib/MANIFEST.MF.sig is malformed (size {} bytes) — aborting", sigLength);
                LauncherDialogs.error("Security alert: lib/MANIFEST.MF signature invalid. Startup aborted.");
                System.exit(1);
                return;
            }

            StartupEvaluator.Evaluation reevaluated = StartupEvaluator.evaluate(
                    ROOT_MANIFEST, ROOT_SIGNATURE, LIB_MANIFEST, LIB_SIGNATURE, trustedKey, jreMajor);
            if (reevaluated.action() == StartupAction.LIB_SIGNATURE_MISSING) {
                LauncherDialogs.error("Unable to obtain lib/MANIFEST.MF signature. Startup aborted.");
                System.exit(1);
            } else {
                handle(reevaluated, jreMajor, args, trustedKey);
            }
        } catch (Exception e) {
            LOGGER.error("Failed to download/verify lib/MANIFEST.MF.sig", e);
            LauncherDialogs.error("Failed to obtain lib/MANIFEST.MF signature: " + e.getMessage());
            System.exit(1);
        }
    }

    /** Step 3: prepare the JRE migration, then launch {@code migration.exe} and exit. */
    private static void handleJreMigration(Manifest verifiedRootManifest, PublicKey trustedKey) {
        LOGGER.info("Version change on JRE 11 — preparing JRE migration (step 3)");
        // The slow work (download lib.zip, verify sig/hash, unzip jre21) happens inside stage(); show an
        // indeterminate progress window during it. The launcher deliberately shows NO completion dialog —
        // it must exit right after launching migration.exe, and the exe owns the terminal success/error
        // message. On any failure the window is closed before the error dialog so the modeless spinner
        // never sits behind a modal alert; on success it dies with the JVM at exit.
        LauncherDialogs.ProgressHandle progress = LauncherDialogs.progress("Preparing the update. Please wait…");
        try {
            LauncherConfig config = LauncherConfig.load(CONFIG_FILE);
            String version = requireVersion(ManifestVerifier.getVersion(verifiedRootManifest));
            JreMigrationStager.stage(APP_ROOT, verifiedRootManifest,
                    config.libManifestUrl(version), config.libManifestSigUrl(version), config.libZipUrl(version),
                    config.rootArtifactBaseUrl(version), trustedKey, CONNECT_TIMEOUT, READ_TIMEOUT,
                    progress::update, progress::message);
            // stage() has verified migration.exe against the signature-verified root manifest and copied
            // it (with rollback.exe) to the app root. Launch it detached and exit so the JVM releases
            // jre/bin/* for the swap; migration.exe shows its own progress/result dialog and, on failure,
            // invokes rollback.exe.
            LOGGER.info("JRE migration staged — launching migration.exe and exiting");
            MigrationLauncher.launch(APP_ROOT);
            System.exit(0);
        } catch (IntegrityRestoredException e) {
            progress.close();
            // Case A / Case D: a migration artifact failed its hash under a VALID manifest signature and
            // was re-downloaded and verified. Nothing is broken any more, so this is an info dialog and a
            // clean exit — not an error. The design ends the recovery by asking for a manual restart,
            // which re-enters startup against the repaired artifacts.
            LOGGER.warn("Migration artifacts restored from the upgrade server: {}", e.getRestored());
            LauncherDialogs.info("Integrity restored. Please exit & restart the application manually.");
            System.exit(0);
        } catch (SecurityException e) {
            progress.close();
            // Case B propagated from stage(): show the security alert, consistent with handleLibUpdate,
            // rather than the generic "failed to prepare" message that would invite a retry of a tamper.
            LOGGER.error("Security alert preparing JRE migration", e);
            LauncherDialogs.error("Security alert: lib/MANIFEST.MF signature invalid. Update aborted.");
            System.exit(1);
        } catch (Exception e) {
            progress.close();
            LOGGER.error("Failed to prepare JRE migration", e);
            LauncherDialogs.error(isOutOfDiskSpace(e)
                    ? "Insufficient disk space while preparing the update. Please free up space and restart."
                    : "Failed to prepare the update: " + e.getMessage());
            System.exit(1);
        }
    }

    /** Step 5: download + verify + stage the new lib into {@code .TEMP/}, then prompt for restart. */
    private static void handleLibUpdate(Manifest verifiedRootManifest, int jreMajor, PublicKey trustedKey) {
        LOGGER.info("Version change on JRE {} — lib-only update path (step 5)", jreMajor);
        // Show an indeterminate progress window while LibUpdater downloads/verifies/stages lib.zip, then
        // dismiss it before the result dialog so the modeless spinner never sits behind a modal message.
        LauncherDialogs.ProgressHandle progress = LauncherDialogs.progress("Preparing the update. Please wait…");
        try {
            LauncherConfig config = LauncherConfig.load(CONFIG_FILE);
            String version = requireVersion(ManifestVerifier.getVersion(verifiedRootManifest));
            LibUpdateResult result = LibUpdater.update(
                    config.libManifestUrl(version), config.libManifestSigUrl(version), config.libZipUrl(version),
                    TEMP_DIR, trustedKey, CONNECT_TIMEOUT, READ_TIMEOUT, progress::update, progress::message);
            progress.close();
            switch (result) {
                case READY_RESTART:
                    LauncherDialogs.info("Update ready. Please restart the application.");
                    System.exit(0);
                    break;
                case ABORT_INVALID_SIGNATURE:
                    LauncherDialogs.error("Security alert: lib/MANIFEST.MF signature invalid. Update aborted.");
                    System.exit(1);
                    break;
                case VERIFY_FAILED:
                    LauncherDialogs.error("Update integrity check failed. Please restart the application to retry.");
                    System.exit(1);
                    break;
                default:
                    // Fail closed: a new LibUpdateResult without a case here must not fall through to a
                    // silent normal exit — abort visibly.
                    LOGGER.error("Unhandled lib update result: {} — aborting", result);
                    LauncherDialogs.error("Update failed: unrecognized result (" + result + ").");
                    System.exit(1);
                    break;
            }
        } catch (Exception e) {
            progress.close();
            LOGGER.error("Lib update failed", e);
            LauncherDialogs.error(isOutOfDiskSpace(e)
                    ? "Insufficient disk space while preparing the update. Please free up space and restart."
                    : "Update failed: " + e.getMessage());
            System.exit(1);
        }
    }

    /**
     * True when {@code e} (or a cause) reports a full disk: the downloader's own pre-check
     * ("Not enough space available to download"), Windows ("There is not enough space on the disk")
     * or Linux ("No space left on device"). Used only to choose the operator message (design N8).
     */
    static boolean isOutOfDiskSpace(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            String message = t.getMessage();
            if (message != null) {
                String m = message.toLowerCase(java.util.Locale.ROOT);
                if (m.contains("not enough space") || m.contains("no space left")) {
                    return true;
                }
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    /**
     * The message shown when an application-root file fails its check and cannot be restored: startup is
     * aborted, and the operator is told the client has to be online to restore it.
     *
     * @param problem what is wrong, from {@link RootFileRestorer#describe}, e.g. "run.bat is corrupt"
     */
    static String rootFileUnrecoverableMessage(String problem, String reason) {
        return problem + " and could not be restored from the upgrade server: " + reason + ".\n\n"
                + "Startup aborted. Connect the client to the network and start the application again; "
                + "the file is restored from the server when the client is online.";
    }

    /** A readable reason for an operator message: the exception message, or its type when it has none. */
    static String reason(Throwable e) {
        String message = e.getMessage();
        return message == null || message.trim().isEmpty() ? e.getClass().getSimpleName() : message;
    }

    /** Validates a resolved manifest version, failing clearly if it is absent/blank. */
    private static String requireVersion(String version) throws IOException {
        if (version == null || version.trim().isEmpty()) {
            throw new IOException(ROOT_MANIFEST.getName() + " is missing the Manifest-Version attribute");
        }
        return version;
    }

    private static PublicKey loadTrustedKey() throws Exception {
        try (InputStream cert = Initialization.class.getClassLoader().getResourceAsStream(TRUSTED_CERT)) {
            if (cert == null) {
                throw new IllegalStateException(TRUSTED_CERT + " not found on the classpath");
            }
            return SignatureVerifier.loadPublicKeyFromCertificate(cert);
        }
    }
}
