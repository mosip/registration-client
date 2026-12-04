/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.registration.launcher;

import io.mosip.registration.launcher.common.DownloadProgressListener;
import io.mosip.registration.launcher.common.LauncherLog;
import io.mosip.registration.launcher.common.ManifestVerifier;
import io.mosip.registration.launcher.common.OperatorAlertListener;
import io.mosip.registration.launcher.common.ResumableDownloader;
import io.mosip.registration.launcher.common.ZipExtractor;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.Manifest;

import static io.mosip.registration.launcher.MigrationArtifacts.DIR_ARTIFACTS;
import static io.mosip.registration.launcher.MigrationArtifacts.DIR_JRE21_TEMP;
import static io.mosip.registration.launcher.MigrationArtifacts.DIR_JRE21_TEMP_PARTIAL;
import static io.mosip.registration.launcher.MigrationArtifacts.DIR_LIB;
import static io.mosip.registration.launcher.MigrationArtifacts.DIR_TEMP;
import static io.mosip.registration.launcher.MigrationArtifacts.DIR_TEMP_RESTORE;
import static io.mosip.registration.launcher.MigrationArtifacts.FILE_JRE21_ZIP;
import static io.mosip.registration.launcher.MigrationArtifacts.FILE_LAUNCHER;
import static io.mosip.registration.launcher.MigrationArtifacts.FILE_MIGRATION_EXE;
import static io.mosip.registration.launcher.MigrationArtifacts.FILE_ROLLBACK_EXE;
import static io.mosip.registration.launcher.MigrationArtifacts.FILE_RUN_BAT;
import static io.mosip.registration.launcher.MigrationArtifacts.FILE_RUN_BAT_BACKUP;

/**
 * Step-3 preparation for the JRE 11 -&gt; 21 migration path (design doc step 3): stages everything
 * {@code migration.exe} needs, <b>except the final "start migration.exe and exit" action</b>, which
 * is blocked on the native-exe toolchain decision (T3) and is performed by the caller.
 * <p>
 * All downloaded/staged content is integrity-verified before it is placed or made runnable: the lib
 * is staged via {@link LibUpdater} (signature + per-file hash + allowlist), and the migration
 * artifacts ({@code jre21.zip}, the exes, {@code _launcher.jar}, {@code run.bat}) are checked against
 * the signature-verified root {@code MANIFEST.MF} before they are unzipped/copied.
 * <p>
 * Idempotent: safe to re-run after an interrupted attempt. Most steps are guarded by an existence
 * check; steps 5 and 6 instead re-copy the exes whenever the app-root copy differs from the
 * just-verified {@code .artifacts/} copy, so the binary that runs is always the binary that was
 * verified (see {@link #copyRequired}). This diverges from design step 3's literal "if not in app
 * root -> copy" wording, which assumes the app root can only ever hold THIS migration's exe.
 */
public final class JreMigrationStager {

    private static final LauncherLog LOGGER = LauncherLog.get(JreMigrationStager.class);

    /** Artifacts copied from {@code lib/} to {@code .artifacts/} during the one-time {@code <1.3.0 -> 1.3.0} transition. */
    private static final String[] TRANSITION_ARTIFACTS = {
            FILE_LAUNCHER, FILE_JRE21_ZIP, FILE_MIGRATION_EXE, FILE_ROLLBACK_EXE, FILE_RUN_BAT
    };

    /**
     * Artifacts {@code migration.exe} copies out of {@code .artifacts/} <b>after</b> it has emptied
     * {@code lib/} and renamed the new JRE over {@code jre/} — past the point where its own rollback
     * trigger is switched off. If either is missing there, the migration fails with the old lib gone,
     * the new JRE in place and no {@code _launcher.jar} to boot: an unbootable install that no retry
     * can repair. Presence is therefore required <i>before</i> the exe is ever started, which is the
     * only point at which failing is still safe (design constraint 5: a failed migration must remain
     * rollback-able). Note this cannot be left to
     * {@link #verifyArtifactsAgainstRootManifest} — that skips absent artifacts the root manifest does
     * not list, since there is nothing to restore them against.
     */
    private static final String[] MIGRATION_INPUTS = {FILE_LAUNCHER, FILE_RUN_BAT};

    /**
     * Migration artifacts that must be integrity-checked against the signed root manifest before use.
     * <p>
     * {@code run.bat} is included because {@code migration.exe} copies {@code .artifacts/run.bat} into
     * the application root, where it becomes the script that launches the client — so it is as
     * execution-sensitive as the exes, and the design's Case-A scenario (N3) expects its hash to be
     * checked. A <i>mismatching</i> artifact is recovered in place by re-downloading it from the
     * upgrade server (Case A / Case D for root-level files, see
     * {@code design/registration/registration-upgrade.md}). Two things still fail closed, because
     * re-downloading resolves neither: an artifact with no manifest entry to verify a fresh copy
     * against, and a fresh copy that itself fails the hash. An artifact that is <i>absent</i> is
     * restored the same way when the manifest lists it; an absent <i>unlisted</i> one is skipped, and
     * step 8 then refuses to start the swap without it.
     */
    private static final String[] VERIFIED_ROOT_ARTIFACTS = {
            FILE_JRE21_ZIP, FILE_MIGRATION_EXE, FILE_ROLLBACK_EXE, FILE_LAUNCHER, FILE_RUN_BAT
    };

    private JreMigrationStager() {
        // utility class
    }

    /**
     * Prepares the JRE migration. After this returns, the caller should launch {@code migration.exe}
     * and exit the JVM.
     *
     * @param root                the application root
     * @param verifiedRootManifest the signature-verified root {@code MANIFEST.MF}, parsed from the
     *                            bytes whose {@code .sig} {@link StartupEvaluator} already checked —
     *                            passed in (not re-read from disk) so the integrity gate below cannot
     *                            be subverted by a {@code ./MANIFEST.MF} swapped after that check
     * @param libManifestUrl      URL of {@code lib/MANIFEST.MF} for the target version
     * @param libManifestSigUrl   URL of {@code lib/MANIFEST.MF.sig}
     * @param libZipUrl           URL of {@code lib.zip}
     * @param rootArtifactBaseUrl base URL the root artifacts are served from (trailing {@code /}), used
     *                            to restore one whose local copy fails its hash
     * @param trustedKey          public key from the embedded {@code provider.pem}
     * @param connectTimeout      connection timeout (ms)
     * @param readTimeout         read timeout (ms)
     * @throws IntegrityRestoredException if a root artifact failed its hash and was restored from the
     *                           server — the migration is abandoned and the operator asked to restart
     * @throws IOException       if a required artifact is missing or fails integrity verification
     * @throws SecurityException if the downloaded {@code lib/MANIFEST.MF.sig} is invalid (possible
     *                           tamper/MITM) — surfaced distinctly so the operator sees a security
     *                           alert rather than a generic failure
     */
    public static void stage(File root, Manifest verifiedRootManifest,
                             String libManifestUrl, String libManifestSigUrl, String libZipUrl,
                             String rootArtifactBaseUrl, PublicKey trustedKey,
                             int connectTimeout, int readTimeout) throws IOException {
        stage(root, verifiedRootManifest, libManifestUrl, libManifestSigUrl, libZipUrl,
                rootArtifactBaseUrl, trustedKey, connectTimeout, readTimeout, null, null);
    }

    /**
     * As {@link #stage(File, Manifest, String, String, String, String, PublicKey, int, int)},
     * additionally reporting download byte progress to {@code progress} and operator-facing status
     * lines to {@code alerts} (either may be {@code null}): the step now running (checking, downloading
     * with megabytes received, unpacking, verifying, switching to Java 21) as well as the design's
     * integrity-restore alert.
     */
    public static void stage(File root, Manifest verifiedRootManifest,
                             String libManifestUrl, String libManifestSigUrl, String libZipUrl,
                             String rootArtifactBaseUrl, PublicKey trustedKey,
                             int connectTimeout, int readTimeout,
                             DownloadProgressListener progress, OperatorAlertListener alerts)
            throws IOException {
        File artifacts = new File(root, DIR_ARTIFACTS);
        File temp = new File(root, DIR_TEMP);
        File lib = new File(root, DIR_LIB);
        File jre21Temp = new File(root, DIR_JRE21_TEMP);
        Files.createDirectories(artifacts.toPath());

        // 1. <1.3.0 -> 1.3.0 transition: protect artifacts by copying lib/* -> .artifacts/* before lib cleanup.
        for (String name : TRANSITION_ARTIFACTS) {
            File inLib = new File(lib, name);
            File inArtifacts = new File(artifacts, name);
            if (inLib.exists() && !inArtifacts.exists()) {
                LOGGER.info("Transition: copying {} from lib/ to .artifacts/", name);
                copy(inLib, inArtifacts);
            }
        }

        // 2. integrity-check the migration artifacts against the signature-verified root manifest
        //    BEFORE any of them are unzipped (jre21.zip) or made runnable (exes / _launcher.jar).
        //    A local copy that fails its hash is restored from the upgrade server rather than aborting:
        //    the manifest's signature is valid, so the manifest is trustworthy and only the file is bad.
        status(alerts, "Checking the update files…");
        List<String> restored = verifyArtifactsAgainstRootManifest(verifiedRootManifest, artifacts, root,
                rootArtifactBaseUrl, connectTimeout, readTimeout, progress, alerts);
        if (!restored.isEmpty()) {
            // Case A / Case D close with "Integrity restored. Please exit & restart the application
            // manually." — so stop here instead of migrating on. Restarting re-enters startup with the
            // repaired artifacts and re-evaluates every gate from scratch, which is what makes the
            // recovery safe: this run already read some of those bytes (and the operator has just been
            // told the install was tampered with), so continuing would migrate on a half-checked state.
            throw new IntegrityRestoredException(restored);
        }

        // 3. stage the lib into .TEMP/ with full verification (signature + per-file hash + allowlist).
        LibUpdateResult libResult = LibUpdater.update(libManifestUrl, libManifestSigUrl, libZipUrl,
                temp, trustedKey, connectTimeout, readTimeout, progress, alerts);
        if (libResult == LibUpdateResult.ABORT_INVALID_SIGNATURE) {
            // Case B (tamper/MITM): preserve the security distinction across the stage() boundary so the
            // operator sees the same "signature invalid" alert as the lib-only update path, not a
            // generic "failed to prepare" message that invites a retry.
            throw new SecurityException("lib/MANIFEST.MF signature is invalid (possible tamper/MITM)");
        }
        if (libResult != LibUpdateResult.READY_RESTART) {
            throw new IOException("lib staging failed integrity verification: " + libResult);
        }

        // 4. unzip the verified jre21.zip -> jre21_temp/ (only if not already staged).
        //    Extraction goes into jre21_temp.partial/ and is renamed to jre21_temp/ only on success, so
        //    a crash mid-unzip can never leave a half-written tree named jre21_temp/. Testing
        //    jre21Temp.exists() on its own treated such a tree as staged: the next start skipped step 4
        //    and reported success, and migration.exe promoted a broken JRE over the working one -- an
        //    unbootable client. The design requires exactly this split: a partial tree is discarded and
        //    the unzip re-attempted, while a COMPLETE one is skipped so a re-invoked migration.exe stays
        //    idempotent instead of re-extracting ~200MB. migration.exe uses the same
        //    jre21_temp.partial/ protocol, so a tree left behind by either component is discarded and
        //    re-extracted by the other.
        //    NOTE: this makes jre21_temp/ trustworthy against interruption, NOT against tampering -- it
        //    is the one migration input with no hash in the root manifest. Anything able to plant a
        //    directory in the app root can equally overwrite lib/_launcher.jar, so this adds no exposure
        //    the installation does not already have.
        //
        //    The stale-partial cleanup sits OUTSIDE the skip: a run that was interrupted mid-unzip and
        //    then completed on a later attempt leaves jre21_temp.partial/ behind forever otherwise --
        //    rollback.exe removes only jre21_temp/, and MigrationCleaner runs solely on normal startup,
        //    which is unreachable while the version mismatch driving this migration persists.
        File partial = new File(root, DIR_JRE21_TEMP_PARTIAL);
        if (partial.exists() && !MigrationCleaner.deleteRecursively(partial)) {
            throw new IOException("Could not clear stale " + partial.getPath()
                    + " left by an interrupted extraction");
        }
        if (!jre21Temp.exists()) {
            File jre21Zip = new File(artifacts, FILE_JRE21_ZIP);
            if (!jre21Zip.exists()) {
                throw new IOException("Missing " + jre21Zip.getPath() + " required for JRE migration");
            }
            status(alerts, "Unpacking Java 21…");
            ZipExtractor.extract(jre21Zip, partial);
            try {
                // Files.move, not File.renameTo: renameTo returns a bare false that discards the OS
                // error, and on Windows a transient handle on any one of the thousands of just-written
                // JRE files (indexer, AV scan) is enough to fail it. An exception carries the real cause
                // into the log instead of an unexplained abort, and copyRequired below already reasons
                // about this same Windows hazard.
                Files.move(partial.toPath(), jre21Temp.toPath());
            } catch (IOException e) {
                // Leave the extracted tree under .partial/: the next attempt clears and re-extracts it.
                // Promoting it by any other route would defeat the completeness guarantee.
                throw new IOException("Could not finalize the extracted JRE: " + partial.getPath()
                        + " -> " + jre21Temp.getPath(), e);
            }
        }

        // 5 & 6. copy the verified migration.exe / rollback.exe -> app root. Required now that the
        //    build pipeline produces them: fail closed if either is missing rather than leave the
        //    launcher with no binary to run. Overwrites any app-root copy from a prior attempt so the
        //    binary that runs is always the one verified above.
        copyRequired(verifiedRootManifest, FILE_MIGRATION_EXE,
                new File(artifacts, FILE_MIGRATION_EXE), new File(root, FILE_MIGRATION_EXE));
        copyRequired(verifiedRootManifest, FILE_ROLLBACK_EXE,
                new File(artifacts, FILE_ROLLBACK_EXE), new File(root, FILE_ROLLBACK_EXE));

        // 7. backup run.bat -> run.bat_jre11 (once)
        File runBat = new File(root, FILE_RUN_BAT);
        File runBatBackup = new File(root, FILE_RUN_BAT_BACKUP);
        if (runBat.exists() && !runBatBackup.exists()) {
            LOGGER.info("Backing up run.bat -> run.bat_jre11");
            copy(runBat, runBatBackup);
        }

        // A successful-start marker from an earlier attempt must not let step 6 delete the jre11/ backup
        // this migration is about to create before the migrated client has started.
        Files.deleteIfExists(new File(root, MigrationArtifacts.FILE_STARTUP_VERIFIED).toPath());

        // 8. last gate before the point of no return: everything migration.exe will consume from
        //    .artifacts/ after the swap must actually be there. Verified already (step 2) if present;
        //    this closes the "absent artifacts are skipped" hole in that check.
        requireMigrationInputs(artifacts);

        status(alerts, "Switching to Java 21. The application will close and restart…");
        LOGGER.info("JRE migration staged (verified); caller should now launch migration.exe and exit");
    }

    /**
     * Verifies each migration artifact in {@code .artifacts/} against its hash in the
     * signature-verified root manifest, restoring any that fails, or is missing, from the upgrade server.
     * <p>
     * A hash mismatch under a <i>valid</i> manifest signature means the manifest is trustworthy and the
     * local file was tampered with or corrupted, which the design treats as safely recoverable (Case A /
     * Case D): re-download, verify, put back. Two conditions still fail closed, because no amount of
     * re-downloading fixes either — an artifact present but absent from the manifest (there is nothing
     * to verify a fresh copy against), and a freshly downloaded copy that itself fails the hash (then it
     * is the server's copy that disagrees with the signed manifest, not the local one).
     *
     * @return the artifacts that were restored, in check order; empty when everything already matched
     */
    private static List<String> verifyArtifactsAgainstRootManifest(
            Manifest rootMf, File artifacts, File root, String rootArtifactBaseUrl,
            int connectTimeout, int readTimeout, DownloadProgressListener progress,
            OperatorAlertListener alerts) throws IOException {
        List<String> restored = new ArrayList<>();
        for (String name : VERIFIED_ROOT_ARTIFACTS) {
            File artifact = new File(artifacts, name);
            boolean present = artifact.exists();
            if (!present && !ManifestVerifier.hasEntry(rootMf, name)) {
                // Absent and unlisted: there is nothing to restore it against. The later steps decide
                // whether it was required (requireMigrationInputs / copyRequired fail closed).
                continue;
            }
            if (present && !ManifestVerifier.hasEntry(rootMf, name)) {
                // Fail closed: an artifact that is physically present but absent from the
                // signature-verified root manifest cannot be integrity-checked. Refuse to unzip/copy/
                // make it runnable rather than trusting unverifiable bytes — this matters most for the
                // T3 "launch migration.exe" step, which must never execute an unverified binary.
                // (Requires T5 to list jre21.zip/migration.exe/rollback.exe/_launcher.jar in the root
                // manifest; until then a missing entry correctly aborts the migration.)
                throw new IOException("Root manifest has no integrity entry for migration artifact: "
                        + name + " — refusing to use an unverifiable artifact");
            }
            if (present && ManifestVerifier.fileMatches(rootMf, name, artifact)) {
                LOGGER.info("Verified migration artifact against root manifest: {}", name);
                continue;
            }
            // A listed artifact that is MISSING is restored the same way as a corrupt one. This is what a
            // retry after a late rollback needs: once migration.exe has emptied lib/, rollback.exe
            // removes .artifacts/ and no copy of jre21.zip / the exes / run.bat is left on the machine.
            // The design requires the operator be told before the re-download starts, in these words.
            alert(alerts, present ? name + " integrity check failed. Restoring from server..."
                    : name + " is missing. Restoring from server...");
            try {
                restoreFromServer(rootMf, name, artifact, root, rootArtifactBaseUrl,
                        connectTimeout, readTimeout, progress);
            } catch (IOException e) {
                // Repairs already made are real and on disk. The run still fails, but neither the log
                // nor a reader of it should conclude that nothing was restored: the next start will
                // find those artifacts intact and only re-attempt the one that failed here.
                if (!restored.isEmpty()) {
                    LOGGER.warn("Restored {} before {} failed to restore; those repairs are in place",
                            restored, name);
                }
                throw e;
            }
            restored.add(name);
        }
        return restored;
    }

    /**
     * Case A / Case D recovery for a single root artifact: re-download it, verify the fresh copy against
     * the signature-verified root manifest, and only then put it back into {@code .artifacts/}.
     * <p>
     * The download lands in a scratch directory rather than straight over the bad copy, so a failed or
     * half-written fetch cannot also destroy the copy already on disk; {@code .artifacts/} is touched
     * only once the new bytes have been proven to match the signed manifest. That directory is
     * {@link MigrationArtifacts#DIR_TEMP_RESTORE}, a sibling of {@code .TEMP/} and never inside it:
     * see that constant for why a partial download must not be left where {@code run.bat} will copy
     * it into {@code lib/}.
     */
    private static void restoreFromServer(Manifest rootMf, String name, File artifact, File root,
                                          String rootArtifactBaseUrl, int connectTimeout, int readTimeout,
                                          DownloadProgressListener progress) throws IOException {
        File staging = new File(root, DIR_TEMP_RESTORE);
        Files.createDirectories(staging.toPath());
        // An interrupted download throws here, keeping <name>.part in the staging directory so the next
        // attempt resumes instead of re-fetching (~200MB, for jre21.zip).
        ResumableDownloader.download(rootArtifactBaseUrl + name, staging.getPath(), name,
                connectTimeout, readTimeout, progress);
        File staged = new File(staging, name);
        try {
            if (!ManifestVerifier.fileMatches(rootMf, name, staged)) {
                throw new IOException("Restored " + name + " still fails its root-manifest hash "
                        + "— refusing to use it");
            }
            copy(staged, artifact);
            LOGGER.info("Restored migration artifact from the upgrade server: {}", name);
        } finally {
            // The download completed, so the bytes are either in place or known bad: drop the scratch
            // copy either way rather than leave a stale (possibly ~200MB) file behind. Reached only
            // after a COMPLETE download, so this never discards a partial that could have resumed.
            if (!MigrationCleaner.deleteRecursively(staging)) {
                LOGGER.warn("Could not clear the restore staging directory {}", staging.getPath());
            }
        }
    }

    /**
     * Fails closed unless every {@link #MIGRATION_INPUTS} entry is staged in {@code .artifacts/}.
     */
    private static void requireMigrationInputs(File artifacts) throws IOException {
        for (String name : MIGRATION_INPUTS) {
            File staged = new File(artifacts, name);
            if (!staged.exists()) {
                throw new IOException(name + " missing from .artifacts/ — migration.exe installs it after "
                        + "the JRE swap, where rollback is no longer possible; refusing to start the swap");
            }
        }
    }

    private static void copyRequired(Manifest rootMf, String name, File src, File dst) throws IOException {
        if (!src.exists()) {
            // The exes are produced by the build pipeline (configure.sh) and staged into .artifacts/; a
            // missing one is a broken bundle -> fail closed rather than leave the launcher with no
            // migration.exe / rollback.exe to run.
            throw new IOException(src.getName() + " missing from .artifacts/ — required to run the JRE migration");
        }
        // Re-copy only when the app-root copy does not already match the SIGNED root manifest. Checking
        // dst against the manifest (rather than hashing .artifacts/ a second time) costs one hash instead
        // of two and asserts the property that actually matters -- the binary that runs is the one the
        // manifest approves -- without depending on an earlier, unrelated method having verified src.
        // A root copy left behind by an earlier attempt can be a DIFFERENT version (or one never checked
        // against THIS manifest), and it is the copy MigrationLauncher executes — so the verified binary
        // and the running binary must never be allowed to diverge. Comparing first, rather than always
        // overwriting, keeps the re-run safe on Windows: a still-running (or AV-held) exe locks its own
        // image, and an unconditional REPLACE_EXISTING copy would throw AccessDeniedException and turn a
        // resumable retry into a permanent abort.
        if (dst.exists() && ManifestVerifier.fileMatches(rootMf, name, dst)) {
            return;
        }
        copy(src, dst);
    }

    /** Logs an operator-facing line and, when a listener is wired, shows it. Never fails the upgrade. */
    private static void alert(OperatorAlertListener alerts, String message) {
        LOGGER.warn(message);
        if (alerts == null) {
            return;
        }
        try {
            alerts.onAlert(message);
        } catch (RuntimeException e) {
            // A status line must never break the upgrade it is reporting on.
            LOGGER.warn("Could not surface the operator alert ({})", e.getMessage());
        }
    }

    /**
     * Shows an operator-facing step line when a listener is wired. Unlike {@link #alert} it is not
     * logged as a warning: it reports normal progress, which the surrounding steps already log.
     * Never fails the upgrade.
     */
    private static void status(OperatorAlertListener alerts, String message) {
        if (alerts == null) {
            return;
        }
        try {
            alerts.onAlert(message);
        } catch (RuntimeException e) {
            // A status line must never break the upgrade it is reporting on.
            LOGGER.warn("Could not show the status line ({})", e.getMessage());
        }
    }

    private static void copy(File src, File dst) throws IOException {
        File parent = dst.getAbsoluteFile().getParentFile();
        if (parent != null) {
            Files.createDirectories(parent.toPath());
        }
        Files.copy(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
}
