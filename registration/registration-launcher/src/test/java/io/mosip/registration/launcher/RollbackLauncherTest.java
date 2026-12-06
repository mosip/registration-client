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

/** Automatic recovery on an unidentifiable JRE (design Scenario 3, N7): rollback.exe is verified, then started. */
public class RollbackLauncherTest {

    private static final byte[] GOOD = "rollback-exe-1.3.0".getBytes(StandardCharsets.UTF_8);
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
    public void verifiedRootCopyIsStartedDetachedWithThisPid() throws IOException {
        File root = folder.getRoot();
        File exe = write(new File(root, "rollback.exe"), GOOD);
        AtomicReference<ProcessBuilder> started = new AtomicReference<>();

        RollbackLauncher.launch(root, manifest(HashUtil.sha256Hex(GOOD)), null, 1000, 1000, started::set);

        ProcessBuilder pb = started.get();
        assertNotNull(pb);
        assertEquals(exe.getAbsolutePath(), pb.command().get(0));
        assertEquals("--wait-pid", pb.command().get(1));
        assertEquals(Long.toString(ProcessHandle.current().pid()), pb.command().get(2));
        assertEquals(root, pb.directory());
    }

    @Test
    public void tamperedRootCopyIsReplacedFromArtifacts() throws IOException {
        File root = folder.getRoot();
        write(new File(root, "rollback.exe"), TAMPERED);
        write(new File(new File(root, ".artifacts"), "rollback.exe"), GOOD);
        AtomicReference<ProcessBuilder> started = new AtomicReference<>();

        RollbackLauncher.launch(root, manifest(HashUtil.sha256Hex(GOOD)), null, 1000, 1000, started::set);

        assertNotNull(started.get());
        assertArrayEquals(GOOD, Files.readAllBytes(new File(root, "rollback.exe").toPath()));
    }

    @Test
    public void missingCopyIsDownloadedVerifiedAndPlaced() throws IOException {
        File root = folder.getRoot();
        String base = serve("/v/lib/rollback.exe", GOOD);
        AtomicReference<ProcessBuilder> started = new AtomicReference<>();

        RollbackLauncher.launch(root, manifest(HashUtil.sha256Hex(GOOD)), base, 5000, 5000, started::set);

        assertNotNull(started.get());
        assertArrayEquals(GOOD, Files.readAllBytes(new File(root, "rollback.exe").toPath()));
        assertFalse("the staged download is removed", new File(root, ".TEMP.restore/rollback.exe").exists());
    }

    @Test
    public void downloadThatFailsItsHashIsNotStarted() throws IOException {
        File root = folder.getRoot();
        String base = serve("/v/lib/rollback.exe", TAMPERED);
        AtomicReference<ProcessBuilder> started = new AtomicReference<>();
        try {
            RollbackLauncher.launch(root, manifest(HashUtil.sha256Hex(GOOD)), base, 5000, 5000, started::set);
            fail("expected IOException for a rollback.exe that fails its hash");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("hash"));
        }
        assertNull(started.get());
        assertFalse(new File(root, "rollback.exe").exists());
        assertFalse(new File(root, ".TEMP.restore/rollback.exe").exists());
    }

    @Test
    public void noVerifiedCopyAndNoServerIsNotStarted() throws IOException {
        File root = folder.getRoot();
        write(new File(root, "rollback.exe"), TAMPERED);
        AtomicReference<ProcessBuilder> started = new AtomicReference<>();
        try {
            RollbackLauncher.launch(root, manifest(HashUtil.sha256Hex(GOOD)), null, 1000, 1000, started::set);
            fail("expected IOException when no verified rollback.exe is available");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("rollback.exe"));
        }
        assertNull(started.get());
    }

    @Test
    public void rollbackExeNotInManifestIsNotStarted() throws IOException {
        File root = folder.getRoot();
        write(new File(root, "rollback.exe"), GOOD);
        AtomicReference<ProcessBuilder> started = new AtomicReference<>();
        try {
            RollbackLauncher.launch(root, manifest(null), null, 1000, 1000, started::set);
            fail("expected IOException when the manifest does not list rollback.exe");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("not listed"));
        }
        assertNull(started.get());
    }

    private static Manifest manifest(String rollbackHash) {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.3.0");
        if (rollbackHash != null) {
            Attributes attrs = new Attributes();
            attrs.put(Attributes.Name.CONTENT_TYPE, rollbackHash);
            manifest.getEntries().put("rollback.exe", attrs);
        }
        return manifest;
    }

    private String serve(String path, byte[] body) throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            if (!path.equals(exchange.getRequestURI().getPath())) {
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
