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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Case A for application-root files (#807 AC11). */
public class RootFileRestorerTest {

    private static final byte[] GOOD = "start jre\\bin\\javaw -cp lib/* Initialization\r\n".getBytes(StandardCharsets.UTF_8);
    private static final byte[] TAMPERED = "start evil.exe\r\n".getBytes(StandardCharsets.UTF_8);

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
    public void intactRunBatIsNotReported() throws IOException {
        File root = folder.getRoot();
        write(new File(root, "run.bat"), GOOD);
        assertTrue(RootFileRestorer.findFailing(root, manifestWithRunBat()).isEmpty());
    }

    @Test
    public void tamperedOrMissingRunBatIsReported() throws IOException {
        File root = folder.getRoot();
        assertEquals(Collections.singletonList("run.bat"), RootFileRestorer.findFailing(root, manifestWithRunBat()));
        write(new File(root, "run.bat"), TAMPERED);
        assertEquals(Collections.singletonList("run.bat"), RootFileRestorer.findFailing(root, manifestWithRunBat()));
    }

    @Test
    public void describeSaysWhetherTheFileIsCorruptOrMissing() throws IOException {
        File root = folder.getRoot();
        assertEquals("run.bat is missing", RootFileRestorer.describe(root, Collections.singletonList("run.bat")));
        write(new File(root, "run.bat"), TAMPERED);
        assertEquals("run.bat is corrupt (integrity check failed)",
                RootFileRestorer.describe(root, Collections.singletonList("run.bat")));
    }

    @Test
    public void runBatNotInManifestIsNotChecked() throws IOException {
        File root = folder.getRoot();
        write(new File(root, "run.bat"), TAMPERED);
        assertTrue(RootFileRestorer.findFailing(root, manifest(null)).isEmpty());
    }

    @Test
    public void tamperedRunBatIsDownloadedVerifiedStagedAndPlacedOnTheNextStart() throws IOException {
        File root = folder.getRoot();
        write(new File(root, "run.bat"), TAMPERED);
        Manifest manifest = manifestWithRunBat();
        String base = serve("/v/lib/run.bat", GOOD);
        List<String> alerts = new ArrayList<>();

        RootFileRestorer.stage(root, manifest, Collections.singletonList("run.bat"), base, 5000, 5000, alerts::add);

        assertEquals(Collections.singletonList("run.bat integrity check failed. Restoring from server..."), alerts);
        assertArrayEquals("not placed until the restart", TAMPERED, read(new File(root, "run.bat")));
        assertArrayEquals(GOOD, read(new File(root, ".TEMP.restore/run.bat")));

        assertEquals(Collections.singletonList("run.bat"), RootFileRestorer.applyPending(root, manifest));
        assertArrayEquals(GOOD, read(new File(root, "run.bat")));
        assertFalse(new File(root, ".TEMP.restore/run.bat").exists());
        assertTrue(RootFileRestorer.findFailing(root, manifest).isEmpty());
    }

    @Test
    public void verifiedCopyInArtifactsIsUsedWithoutDownloading() throws IOException {
        File root = folder.getRoot();
        write(new File(root, ".artifacts/run.bat"), GOOD);
        List<String> alerts = new ArrayList<>();

        RootFileRestorer.stage(root, manifestWithRunBat(), Collections.singletonList("run.bat"),
                "http://localhost:1/unreachable/", 1000, 1000, alerts::add);

        assertEquals(Collections.singletonList("run.bat is missing. Restoring from server..."), alerts);
        assertArrayEquals("a missing run.bat is placed at once, so the operator can restart",
                GOOD, read(new File(root, "run.bat")));
        assertFalse(new File(root, ".TEMP.restore/run.bat").exists());
    }

    @Test
    public void missingRunBatIsDownloadedVerifiedAndPlacedImmediately() throws IOException {
        File root = folder.getRoot();
        Manifest manifest = manifestWithRunBat();
        String base = serve("/v/lib/run.bat", GOOD);

        RootFileRestorer.stage(root, manifest, Collections.singletonList("run.bat"), base, 5000, 5000, null);

        assertArrayEquals(GOOD, read(new File(root, "run.bat")));
        assertFalse(new File(root, ".TEMP.restore/run.bat").exists());
        assertTrue(RootFileRestorer.findFailing(root, manifest).isEmpty());
    }

    @Test
    public void missingRunBatWhoseDownloadFailsItsHashIsNotPlaced() throws IOException {
        File root = folder.getRoot();
        String base = serve("/v/lib/run.bat", TAMPERED);
        try {
            RootFileRestorer.stage(root, manifestWithRunBat(), Collections.singletonList("run.bat"), base,
                    5000, 5000, null);
            fail("expected the restore to be rejected");
        } catch (IOException expected) {
            assertFalse(new File(root, "run.bat").exists());
            assertFalse(new File(root, ".TEMP.restore/run.bat").exists());
        }
    }

    @Test
    public void downloadThatFailsItsHashIsRejected() throws IOException {
        File root = folder.getRoot();
        write(new File(root, "run.bat"), TAMPERED);
        String base = serve("/v/lib/run.bat", TAMPERED);
        try {
            RootFileRestorer.stage(root, manifestWithRunBat(), Collections.singletonList("run.bat"), base,
                    5000, 5000, null);
            fail("expected the restore to be rejected");
        } catch (IOException expected) {
            assertFalse(new File(root, ".TEMP.restore/run.bat").exists());
        }
    }

    @Test
    public void stagedCopyThatNoLongerMatchesIsDiscarded() throws IOException {
        File root = folder.getRoot();
        write(new File(root, "run.bat"), TAMPERED);
        write(new File(root, ".TEMP.restore/run.bat"), TAMPERED);

        assertTrue(RootFileRestorer.applyPending(root, manifestWithRunBat()).isEmpty());
        assertFalse(new File(root, ".TEMP.restore/run.bat").exists());
        assertArrayEquals(TAMPERED, read(new File(root, "run.bat")));
    }

    private static Manifest manifestWithRunBat() {
        return manifest(HashUtil.sha256Hex(GOOD));
    }

    private static Manifest manifest(String runBatHash) {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.3.0");
        if (runBatHash != null) {
            Attributes attrs = new Attributes();
            attrs.put(Attributes.Name.CONTENT_TYPE, runBatHash);
            manifest.getEntries().put("run.bat", attrs);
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

    private static void write(File file, byte[] bytes) throws IOException {
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), bytes);
    }

    private static byte[] read(File file) throws IOException {
        return Files.readAllBytes(file.toPath());
    }
}
