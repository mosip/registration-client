package io.mosip.registration.test.update;

import io.mosip.registration.update.StartupVerifiedMarker;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StartupVerifiedMarkerTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void recordsTheVersionFromTheRootManifest() throws Exception {
        File root = folder.getRoot();
        Files.write(new File(root, "MANIFEST.MF").toPath(),
                "Manifest-Version: 1.3.0\r\n\r\n".getBytes(StandardCharsets.UTF_8));

        assertTrue(StartupVerifiedMarker.record(root));

        assertEquals("1.3.0", new String(Files.readAllBytes(new File(root, ".startup-verified").toPath()),
                StandardCharsets.UTF_8));
    }

    @Test
    public void writesNothingWithoutARootManifestVersion() throws Exception {
        File root = folder.getRoot();
        assertFalse(StartupVerifiedMarker.record(root));

        Files.write(new File(root, "MANIFEST.MF").toPath(), "Created-By: test\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        assertFalse(StartupVerifiedMarker.record(root));

        assertFalse(new File(root, ".startup-verified").exists());
    }
}
