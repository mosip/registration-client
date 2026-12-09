package io.mosip.registration.update;

import io.mosip.kernel.core.util.HMACUtils2;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

public class ManifestCreator {

    private static final Logger logger = LoggerFactory.getLogger(ManifestCreator.class);
    private static final String MANIFEST_FILE_NAME = "MANIFEST.MF";
    private static final String LIST_MODE = "--list";
    private static final String JAVA_VERSION_OPTION = "--java-version";

    /**
     * Main attribute naming the Java runtime this build ships and needs (the {@code JAVA_VERSION} of the
     * bundled {@code jre/release}, e.g. {@code 21.0.3}). Written into both the root and the lib manifest,
     * so it is covered by their signatures and travels with every backup of {@code MANIFEST.MF}. Manifests
     * from releases before 1.3.0 do not have it; for those the runtime is Java 11 by convention.
     * Read by the launcher ({@code ManifestVerifier.JAVA_VERSION}) and by rollback.exe.
     */
    public static final Attributes.Name JAVA_VERSION = new Attributes.Name("Java-Version");

    public static void main(String[] args) {
        try {
            // Optional leading "--java-version <version>", then either mode below.
            String javaVersion = null;
            if (args.length > 0 && JAVA_VERSION_OPTION.equals(args[0])) {
                if (args.length < 2 || args[1].trim().isEmpty()) {
                    throw new IllegalArgumentException(JAVA_VERSION_OPTION + " needs a value, e.g. 21.0.3");
                }
                javaVersion = args[1].trim();
                args = Arrays.copyOfRange(args, 2, args.length);
            }
            if (args.length == 0) {
                throw new IllegalArgumentException("Usage: [--java-version <javaVersion>] "
                        + "[--list <version> <targetPath> <file1> ...] OR <version> <libraryFolderPath> <targetPath>");
            }
            if (LIST_MODE.equals(args[0])) {
                // --list <version> <targetPath> <file1> [<file2> ...]
                // Builds the root MANIFEST.MF over an explicit, tolerant set of orchestration
                // artifacts (jre21.zip, _launcher.jar, migration.exe, rollback.exe, run.bat).
                // Files that do not exist yet (e.g. artifacts produced by other 1.3.0 sub-tasks)
                // are skipped with a warning rather than failing the build.
                if (args.length < 4) {
                    throw new IllegalArgumentException("Usage: --list <version> <targetPath> <file1> [<file2> ...]");
                }
                String version = args[1];
                String targetPath = args[2];
                List<File> files = new ArrayList<>();
                for (String path : Arrays.asList(args).subList(3, args.length)) {
                    files.add(new File(path));
                }
                createFromFiles(version, javaVersion, new File(targetPath, MANIFEST_FILE_NAME), files);
            } else {
                // <version> <libraryFolderPath> <targetPath>
                if (args.length != 3) {
                    throw new IllegalArgumentException("Usage: <version> <libraryFolderPath> <targetPath>");
                }
                String version = args[0];
                String libraryFolderPath = args[1];
                String targetPath = args[2];
                createFromFolder(version, javaVersion, new File(libraryFolderPath),
                        new File(targetPath, MANIFEST_FILE_NAME));
            }
        } catch (Exception e) {
            // Fail loudly with a non-zero exit so configure.sh (set -e) aborts the build instead of
            // continuing to sign/package a stale or missing MANIFEST.MF. Errors (not Exceptions) are
            // left to propagate uncaught — the JVM still exits non-zero, so the build still aborts.
            logger.error("Failed to create the manifest", e);
            System.exit(1);
        }
    }

    /**
     * Builds a manifest containing one entry per file in {@code libFolder} (per-file integrity
     * hashes). Used for {@code lib/MANIFEST.MF}, which is bundled inside {@code lib.zip}.
     */
    static void createFromFolder(String version, File libFolder, File targetFile) throws Exception {
        createFromFolder(version, null, libFolder, targetFile);
    }

    /** As {@link #createFromFolder(String, File, File)}, also writing {@link #JAVA_VERSION} when given. */
    static void createFromFolder(String version, String javaVersion, File libFolder, File targetFile)
            throws Exception {
        if (!(libFolder.exists() && libFolder.isDirectory())) {
            // Throw (not return) so main() exits non-zero and configure.sh (set -e) aborts at the real
            // cause, rather than continuing to sign a MANIFEST.MF that was never written.
            throw new IllegalStateException("Library folder does not exist or is not a directory: " + libFolder);
        }
        Manifest manifest = newManifest(version, javaVersion);
        File[] children = libFolder.listFiles();
        if (children == null) {
            throw new IllegalStateException("Unable to list files in " + libFolder.getPath());
        }
        for (File file : children) {
            if (file.isFile()) {
                addEntryInManifest(manifest, file);
            } else {
                logger.warn("Skipping non-regular file in manifest folder: {}", file.getName());
            }
        }
        write(manifest, targetFile);
    }

    /**
     * Builds a manifest over an explicit list of files, tolerating files that are absent (logged and
     * skipped). Used for the root {@code ./MANIFEST.MF}, whose orchestration artifacts may be
     * produced by other 1.3.0 sub-tasks and not present at the time this runs.
     */
    static void createFromFiles(String version, File targetFile, List<File> files) throws Exception {
        createFromFiles(version, null, targetFile, files);
    }

    /** As {@link #createFromFiles(String, File, List)}, also writing {@link #JAVA_VERSION} when given. */
    static void createFromFiles(String version, String javaVersion, File targetFile, List<File> files)
            throws Exception {
        Manifest manifest = newManifest(version, javaVersion);
        for (File file : files) {
            if (file.exists() && file.isFile()) {
                addEntryInManifest(manifest, file);
            } else {
                logger.warn("Skipping manifest entry, file not present yet: {}", file.getName());
            }
        }
        write(manifest, targetFile);
    }

    private static Manifest newManifest(String version, String javaVersion) {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, version);
        if (javaVersion != null) {
            manifest.getMainAttributes().put(JAVA_VERSION, javaVersion);
        }
        return manifest;
    }

    private static void write(Manifest manifest, File targetFile) throws Exception {
        try (FileOutputStream out = new FileOutputStream(targetFile)) {
            manifest.write(out);
        }
        logger.info("Created {} ({} entries)", targetFile.getPath(), manifest.getEntries().size());
    }

    private static void addEntryInManifest(Manifest manifest, File file) throws Exception {
        // Stream the file through SHA-256 rather than buffering it whole (jre21.zip is hundreds of MB).
        // The result is byte-for-byte identical to HMACUtils2.digestAsPlainText(readFileToByteArray(file)):
        // generateHash() is a SHA-256 MessageDigest.digest(), and digestAsPlainText formats it as
        // encodeBytesToHex(digest, true /*upper-case*/, BIG_ENDIAN) — reused verbatim here so the
        // manifest hashes stay compatible with the launcher's verifier and validateJarChecksum().
        String hashText = HMACUtils2.encodeBytesToHex(sha256(file), true, ByteOrder.BIG_ENDIAN);
        Attributes attribute = new Attributes();
        attribute.put(Attributes.Name.CONTENT_TYPE, hashText);
        manifest.getEntries().put(file.getName(), attribute);
    }

    /** Computes the SHA-256 digest of {@code file} by streaming it from disk (no full-file buffering). */
    private static byte[] sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file.toPath())) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        return digest.digest();
    }
}
