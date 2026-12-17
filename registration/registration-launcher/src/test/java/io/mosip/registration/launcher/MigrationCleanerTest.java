/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.registration.launcher;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MigrationCleanerTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void cleanup_removesAllPresentArtifacts() throws Exception {
        File base = folder.getRoot();

        File jreTemp = new File(base, "jre21_temp");
        Files.createDirectories(new File(jreTemp, "bin").toPath());
        Files.write(new File(jreTemp, "bin/java.exe").toPath(), "x".getBytes());

        File artifacts = new File(base, ".artifacts");
        Files.createDirectories(artifacts.toPath());
        Files.write(new File(artifacts, "jre21.zip").toPath(), "x".getBytes());

        Files.write(new File(base, "run.bat_jre11").toPath(), "x".getBytes());
        Files.write(new File(base, "migration.exe").toPath(), "x".getBytes());
        Files.write(new File(base, "rollback.exe").toPath(), "x".getBytes());

        List<String> removed = MigrationCleaner.cleanup(base);

        assertTrue(removed.contains("jre21_temp"));
        assertTrue(removed.contains(".artifacts"));
        assertTrue(removed.contains("run.bat_jre11"));
        assertTrue(removed.contains("migration.exe"));
        assertTrue(removed.contains("rollback.exe"));
        assertEquals(5, removed.size());

        assertFalse(jreTemp.exists());
        assertFalse(artifacts.exists());
        assertFalse(new File(base, "run.bat_jre11").exists());
        assertFalse(new File(base, "migration.exe").exists());
        assertFalse(new File(base, "rollback.exe").exists());
    }

    @Test
    public void cleanup_symlinkInsideArtifacts_doesNotDeleteThroughLink() throws Exception {
        File base = folder.getRoot();
        File outsideDir = folder.newFolder("outside");
        File keep = new File(outsideDir, "keep.txt");
        Files.write(keep.toPath(), "keep".getBytes());

        File artifacts = new File(base, ".artifacts");
        Files.createDirectories(artifacts.toPath());
        try {
            // .artifacts/link -> outside (a dir symlink); cleanup must delete the link, not its target.
            Files.createSymbolicLink(new File(artifacts, "link").toPath(), outsideDir.toPath());
        } catch (IOException | UnsupportedOperationException e) {
            Assume.assumeNoException("symlinks not creatable on this platform/privilege", e);
        }

        MigrationCleaner.cleanup(base);

        assertFalse(".artifacts must be removed", artifacts.exists());
        assertTrue("file behind the symlink must survive", keep.exists());
    }

    @Test
    public void cleanup_removesLeftoverPartialJreExtraction() throws Exception {
        File base = folder.getRoot();

        // A previous start was interrupted mid-unzip, leaving jre21_temp.partial/ behind. The migration
        // has since completed, so nothing will ever consume it -- and it holds a full unpacked JRE.
        File partial = new File(base, "jre21_temp.partial");
        Files.createDirectories(new File(partial, "bin").toPath());
        Files.write(new File(partial, "bin/java.exe").toPath(), "x".getBytes());

        List<String> removed = MigrationCleaner.cleanup(base);

        assertTrue("jre21_temp.partial must be reclaimed", removed.contains("jre21_temp.partial"));
        assertFalse(partial.exists());
    }

    @Test
    public void cleanup_noArtifacts_returnsEmpty() {
        List<String> removed = MigrationCleaner.cleanup(folder.getRoot());
        assertTrue(removed.isEmpty());
    }

    @Test
    public void cleanup_onlySomeArtifacts_removesOnlyThose() throws Exception {
        File base = folder.getRoot();
        Files.write(new File(base, "migration.exe").toPath(), "x".getBytes());

        List<String> removed = MigrationCleaner.cleanup(base);

        assertEquals(1, removed.size());
        assertTrue(removed.contains("migration.exe"));
        assertFalse(new File(base, "migration.exe").exists());
    }

    @Test
    public void cleanup_artifactsHoldingAnInterruptedDownload_isKept() throws Exception {
        File root = folder.getRoot();
        File artifacts = new File(root, ".artifacts");
        assertTrue(artifacts.mkdirs());
        // A .part sidecar means an upgrade download was interrupted, not completed. Since the handler
        // now adopts the new ./MANIFEST.MF only after every artifact lands, versions legitimately match
        // in that state -- wiping .artifacts/ here would throw away a resumable ~200MB download.
        Files.write(new File(artifacts, "jre21.zip.part").toPath(), "half-a-jre".getBytes());
        Files.write(new File(artifacts, "jre21.zip.part.meta").toPath(), "etag".getBytes());
        File jre21Temp = new File(root, "jre21_temp");
        assertTrue(jre21Temp.mkdirs());

        List<String> removed = MigrationCleaner.cleanup(root);

        assertTrue("in-progress .artifacts/ must survive cleanup", artifacts.exists());
        assertTrue(new File(artifacts, "jre21.zip.part").exists());
        assertFalse("only .artifacts/ is spared; other artefacts still go", removed.contains(".artifacts"));
        assertFalse("jre21_temp is unrelated to the download and must still be cleaned", jre21Temp.exists());
    }

    @Test
    public void cleanup_artifactsWithNoPartFiles_isRemoved() throws Exception {
        File root = folder.getRoot();
        File artifacts = new File(root, ".artifacts");
        assertTrue(artifacts.mkdirs());
        // A completed migration leaves finalized artifacts and no sidecars -> normal cleanup applies.
        Files.write(new File(artifacts, "jre21.zip").toPath(), "a-whole-jre".getBytes());

        List<String> removed = MigrationCleaner.cleanup(root);

        assertFalse(artifacts.exists());
        assertTrue(removed.contains(".artifacts"));
    }

    @Test
    public void cleanup_artifactsWithAnAbandonedStalePartial_isRemoved() throws Exception {
        File root = folder.getRoot();
        File artifacts = new File(root, ".artifacts");
        assertTrue(artifacts.mkdirs());
        File stale = new File(artifacts, "jre21.zip.part");
        Files.write(stale.toPath(), "half-a-jre".getBytes());
        // An upgrade started and abandoned months ago. Without a retention bound this partial would pin
        // ~200MB on a healthy client forever, because a matched-version startup is exactly the state the
        // in-progress guard protects.
        assertTrue(stale.setLastModified(System.currentTimeMillis() - (60L * 24 * 60 * 60 * 1000)));

        List<String> removed = MigrationCleaner.cleanup(root);

        assertFalse("an abandoned partial must not keep .artifacts/ alive", artifacts.exists());
        assertTrue(removed.contains(".artifacts"));
    }

    private static final String VERSION = "1.3.0";

    @Test
    public void cleanupAfterAVerifiedStartOnMigratedJava21_removesTheJre11Backup() throws Exception {
        File root = folder.getRoot();
        File jre = new File(root, "jre");
        assertTrue(jre.mkdirs());
        File jre11 = jreBackup(root);
        verifiedStartup(root, VERSION);

        List<String> removed = MigrationCleaner.cleanup(root, jre, 21, VERSION);

        assertFalse(jre11.exists());
        assertTrue(removed.contains("jre11"));
        assertTrue("the running runtime must never be touched", jre.exists());
    }

    @Test
    public void firstStartBeforeTheClientHasStarted_keepsTheJre11ButRemovesRollbackExe() throws Exception {
        File root = folder.getRoot();
        File jre = new File(root, "jre");
        assertTrue(jre.mkdirs());
        File jre11 = jreBackup(root);
        Files.write(new File(root, "rollback.exe").toPath(), "x".getBytes());

        List<String> removed = MigrationCleaner.cleanup(root, jre, 21, VERSION);

        assertTrue("the migrated client has not started yet, so the backup stays", jre11.exists());
        assertFalse(removed.contains("jre11"));
        assertTrue(removed.contains("rollback.exe"));

        // The client then starts successfully and records it; the next start reclaims the backup.
        verifiedStartup(root, VERSION);
        assertTrue(MigrationCleaner.cleanup(root, jre, 21, VERSION).contains("jre11"));
        assertFalse(jre11.exists());
    }

    @Test
    public void markerFromAnotherVersion_keepsTheJre11Backup() throws Exception {
        File root = folder.getRoot();
        File jre = new File(root, "jre");
        assertTrue(jre.mkdirs());
        File jre11 = jreBackup(root);
        verifiedStartup(root, "1.2.0.2");

        assertFalse(MigrationCleaner.cleanup(root, jre, 21, VERSION).contains("jre11"));
        assertTrue(jre11.exists());
        assertFalse(MigrationCleaner.cleanup(root, jre, 21, null).contains("jre11"));
        assertTrue(jre11.exists());
    }

    @Test
    public void cleanupOnJava11_keepsTheJre11Backup() throws Exception {
        File root = folder.getRoot();
        File jre = new File(root, "jre");
        assertTrue(jre.mkdirs());
        File jre11 = jreBackup(root);
        verifiedStartup(root, VERSION);

        List<String> removed = MigrationCleaner.cleanup(root, jre, 11, VERSION);

        assertTrue(jre11.exists());
        assertFalse(removed.contains("jre11"));
    }

    @Test
    public void cleanupOnAJava21OutsideTheAppJre_keepsTheJre11Backup() throws Exception {
        File root = folder.getRoot();
        assertTrue(new File(root, "jre").mkdirs());
        File otherJava = folder.newFolder("system-java21");
        File jre11 = jreBackup(root);
        verifiedStartup(root, VERSION);

        List<String> removed = MigrationCleaner.cleanup(root, otherJava, 21, VERSION);

        assertTrue("jre/ itself is not proven to work, so a rollback may still need the backup", jre11.exists());
        assertFalse(removed.contains("jre11"));
        assertTrue(MigrationCleaner.cleanup(root, null, 21, VERSION).isEmpty());
        assertTrue(jre11.exists());
    }

    @Test
    public void cleanupWithoutAJre11Backup_isANoOpForIt() throws Exception {
        File root = folder.getRoot();
        File jre = new File(root, "jre");
        assertTrue(jre.mkdirs());
        verifiedStartup(root, VERSION);

        assertTrue(MigrationCleaner.cleanup(root, jre, 21, VERSION).isEmpty());
        assertTrue(jre.exists());
    }

    @Test
    public void singleArgumentCleanup_neverTouchesTheJre11Backup() throws Exception {
        File root = folder.getRoot();
        File jre11 = jreBackup(root);
        verifiedStartup(root, VERSION);

        assertTrue(MigrationCleaner.cleanup(root).isEmpty());
        assertTrue(jre11.exists());
    }

    private static void verifiedStartup(File root, String version) throws IOException {
        // Trailing newline: the launcher must trim what it reads.
        Files.write(new File(root, ".startup-verified").toPath(), (version + System.lineSeparator()).getBytes());
    }

    private static File jreBackup(File root) throws IOException {
        File jre11 = new File(root, "jre11");
        Files.createDirectories(new File(jre11, "bin").toPath());
        Files.write(new File(jre11, "bin/java.exe").toPath(), "java11".getBytes());
        Files.write(new File(jre11, "release").toPath(), "JAVA_VERSION=\"11.0.8\"".getBytes());
        return jre11;
    }
}
