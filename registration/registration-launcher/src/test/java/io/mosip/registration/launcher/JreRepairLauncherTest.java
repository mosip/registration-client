/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.registration.launcher;

import com.sun.net.httpserver.HttpServer;
import io.mosip.registration.launcher.common.HashUtil;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** JRE repair after the client has started: verified jre21.zip + migration.exe, then migration.exe --repair-jre. */
public class JreRepairLauncherTest {

    private static final byte[] ZIP = "jre21-zip-bytes".getBytes(StandardCharsets.UTF_8);
    private static final byte[] EXE = "migration-exe-1.3.0".getBytes(StandardCharsets.UTF_8);
    private static final byte[] TAMPERED = "evil".getBytes(StandardCharsets.UTF_8);

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private HttpServer server;

    @After
    public void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    public void clientHasStarted_followsTheStartupVerifiedMarker() throws IOException {
        File root = folder.getRoot();
        assertFalse(JreRepairLauncher.clientHasStarted(root));
        write(new File(root, ".startup-verified"), "1.3.0".getBytes(StandardCharsets.UTF_8));
        assertTrue(JreRepairLauncher.clientHasStarted(root));
    }

    @Test
    public void verifiedLocalFiles_startMigrationExeInRepairMode() throws IOException {
        File root = folder.getRoot();
        write(new File(root, ".artifacts/jre21.zip"), ZIP);
        File exe = write(new File(root, "migration.exe"), EXE);
        AtomicReference<ProcessBuilder> started = new AtomicReference<>();

        JreRepairLauncher.launch(root, manifest(true, true), null, 1000, 1000, null, started::set);

        ProcessBuilder pb = started.get();
        assertNotNull(pb);
        assertEquals(Arrays.asList(exe.getAbsolutePath(), "--repair-jre", "--wait-pid",
                Long.toString(ProcessHandle.current().pid())), pb.command());
        assertEquals(root, pb.directory());
    }

    @Test
    public void missingFilesAreDownloadedVerifiedAndPlaced() throws IOException {
        File root = folder.getRoot();
        Map<String, byte[]> files = new HashMap<>();
        files.put("/v/lib/jre21.zip", ZIP);
        files.put("/v/lib/migration.exe", EXE);
        String base = serve(files);
        AtomicReference<ProcessBuilder> started = new AtomicReference<>();
        long[] lastProgress = {-1};

        JreRepairLauncher.launch(root, manifest(true, true), base, 5000, 5000,
                (done, total) -> lastProgress[0] = done, started::set);

        assertNotNull(started.get());
        assertArrayEquals(ZIP, Files.readAllBytes(new File(root, ".artifacts/jre21.zip").toPath()));
        assertArrayEquals(EXE, Files.readAllBytes(new File(root, "migration.exe").toPath()));
        assertEquals(ZIP.length, lastProgress[0]);
        assertFalse(new File(root, ".TEMP.restore/jre21.zip").exists());
        assertFalse(new File(root, ".TEMP.restore/migration.exe").exists());
    }

    @Test
    public void tamperedLocalZipIsReplacedByAVerifiedDownload() throws IOException {
        File root = folder.getRoot();
        write(new File(root, ".artifacts/jre21.zip"), TAMPERED);
        write(new File(root, "migration.exe"), EXE);
        Map<String, byte[]> files = new HashMap<>();
        files.put("/v/lib/jre21.zip", ZIP);
        String base = serve(files);
        AtomicReference<ProcessBuilder> started = new AtomicReference<>();

        JreRepairLauncher.launch(root, manifest(true, true), base, 5000, 5000, null, started::set);

        assertNotNull(started.get());
        assertArrayEquals(ZIP, Files.readAllBytes(new File(root, ".artifacts/jre21.zip").toPath()));
    }

    @Test
    public void zipDownloadThatFailsItsHash_isNotPlacedAndNothingStarts() throws IOException {
        File root = folder.getRoot();
        write(new File(root, "migration.exe"), EXE);
        Map<String, byte[]> files = new HashMap<>();
        files.put("/v/lib/jre21.zip", TAMPERED);
        String base = serve(files);
        AtomicReference<ProcessBuilder> started = new AtomicReference<>();
        try {
            JreRepairLauncher.launch(root, manifest(true, true), base, 5000, 5000, null, started::set);
            fail("expected IOException for a jre21.zip that fails its hash");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("jre21.zip"));
        }
        assertNull(started.get());
        assertFalse(new File(root, ".artifacts/jre21.zip").exists());
        assertFalse(new File(root, ".TEMP.restore/jre21.zip").exists());
    }

    @Test
    public void offlineWithoutLocalZip_nothingStarts() throws IOException {
        File root = folder.getRoot();
        write(new File(root, "migration.exe"), EXE);
        AtomicReference<ProcessBuilder> started = new AtomicReference<>();
        try {
            JreRepairLauncher.launch(root, manifest(true, true), null, 1000, 1000, null, started::set);
            fail("expected IOException without a verified jre21.zip");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("jre21.zip"));
        }
        assertNull(started.get());
    }

    @Test
    public void migrationExeNotInManifest_nothingStarts() throws IOException {
        File root = folder.getRoot();
        write(new File(root, ".artifacts/jre21.zip"), ZIP);
        write(new File(root, "migration.exe"), EXE);
        AtomicReference<ProcessBuilder> started = new AtomicReference<>();
        try {
            JreRepairLauncher.launch(root, manifest(true, false), null, 1000, 1000, null, started::set);
            fail("expected IOException when migration.exe is not listed");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("not listed"));
        }
        assertNull(started.get());
    }

    private static Manifest manifest(boolean listZip, boolean listExe) {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.3.0");
        if (listZip) {
            entry(manifest, "jre21.zip", HashUtil.sha256Hex(ZIP));
        }
        if (listExe) {
            entry(manifest, "migration.exe", HashUtil.sha256Hex(EXE));
        }
        return manifest;
    }

    private static void entry(Manifest manifest, String name, String hash) {
        Attributes attrs = new Attributes();
        attrs.put(Attributes.Name.CONTENT_TYPE, hash);
        manifest.getEntries().put(name, attrs);
    }

    private String serve(Map<String, byte[]> files) throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = files.get(exchange.getRequestURI().getPath());
            if (body == null) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
            exchange.close();
        });
        server.start();
        return "http://localhost:" + server.getAddress().getPort() + "/v/lib/";
    }

    private static File write(File file, byte[] bytes) throws IOException {
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), bytes);
        return file;
    }
}
