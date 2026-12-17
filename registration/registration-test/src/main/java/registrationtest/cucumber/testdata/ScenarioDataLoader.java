package registrationtest.cucumber.testdata;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.apache.commons.io.IOUtils;

import registrationtest.cucumber.config.RegistrationConfig;

/**
 * Loads identity JSON payloads used by registration flows. Feature files select the case;
 * field-level demographic/bio data stays in {@code testdata/*.json}.
 */
public final class ScenarioDataLoader {

    private static final org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(ScenarioDataLoader.class);

    private ScenarioDataLoader() {
    }

    public static String loadCaseJson(String caseName) throws Exception {
        String fileName = caseName.endsWith(".json") ? caseName : caseName + ".json";
        String dataDir = RegistrationConfig.testdataDir();
        File file = firstExisting(
                new File(System.getProperty("user.dir") + dataDir + fileName),
                new File(System.getProperty("user.dir") + "/src/main/resources" + dataDir + fileName),
                new File(System.getProperty("user.dir") + "/repository_eng/" + fileName),
                new File(System.getProperty("user.dir") + "/src/main/resources/repository_eng/" + fileName));
        if (file == null) {
            throw new IllegalArgumentException("Testdata file not found for case '" + caseName
                    + "' under " + dataDir + " (also checked src/main/resources and repository_eng)");
        }
        try (InputStream is = new FileInputStream(file)) {
            String json = IOUtils.toString(is, StandardCharsets.UTF_8);
            logger.info("Loaded testdata for case {} from {}", caseName, file.getAbsolutePath());
            return json;
        }
    }

    private static File firstExisting(File... candidates) {
        for (File candidate : candidates) {
            if (candidate != null && candidate.exists()) {
                return candidate;
            }
        }
        return null;
    }
}
