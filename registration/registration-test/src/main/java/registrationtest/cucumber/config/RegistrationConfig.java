package registrationtest.cucumber.config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import registrationtest.utility.PropertiesUtil;

/**
 * Required-key validation and scenario filter bridging for the Cucumber suite.
 */
public final class RegistrationConfig {

    private static final org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(RegistrationConfig.class);

    public static final String SCENARIO_FILTER_PROPERTY = "cucumber.filter.name";

    private static final String[] REQUIRED_KEYS = {
            "operatorId",
            "operatorPwd",
            "supervisorUserid",
            "supervisorUserpwd",
            "reviewerUserid",
            "reviewerpwd",
            "mosip.hostname",
            "datadir",
            "appLanguage",
            "langcode",
            "test.uin"
    };

    private RegistrationConfig() {
    }

    public static void validateRequired() throws IOException {
        List<String> missing = new ArrayList<>();
        for (String key : REQUIRED_KEYS) {
            String value = PropertiesUtil.getKeyValue(key);
            if (value == null || value.trim().isEmpty()) {
                missing.add(key);
            }
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                    "Missing required registration-test config keys: " + String.join(", ", missing)
                            + ". Set them in config.properties or via REG_CFG_<key> / env.");
        }
        logger.info("Required registration-test config keys are present");
    }

    /**
     * Bridges {@code scenariosToRun} (exact scenario names, comma-separated) to Cucumber's name filter.
     * A JVM {@code -Dcucumber.filter.name=...} already set wins.
     */
    public static void bridgeScenarioFilter() throws IOException {
        if (System.getProperty(SCENARIO_FILTER_PROPERTY) != null
                && !System.getProperty(SCENARIO_FILTER_PROPERTY).isBlank()) {
            logger.info("Using existing {}={}", SCENARIO_FILTER_PROPERTY, System.getProperty(SCENARIO_FILTER_PROPERTY));
            return;
        }

        String scenariosToRun = firstNonBlank(
                System.getProperty("scenariosToRun"),
                PropertiesUtil.getKeyValue("scenariosToRun"));
        if (scenariosToRun == null || scenariosToRun.isBlank()) {
            return;
        }

        String[] names = scenariosToRun.split(",");
        StringBuilder regex = new StringBuilder();
        for (String raw : names) {
            String name = raw.trim();
            if (name.isEmpty()) {
                continue;
            }
            if (regex.length() > 0) {
                regex.append('|');
            }
            regex.append(java.util.regex.Pattern.quote(name));
        }
        if (regex.length() == 0) {
            return;
        }
        System.setProperty(SCENARIO_FILTER_PROPERTY, regex.toString());
        logger.info("Bridged scenariosToRun to {}={}", SCENARIO_FILTER_PROPERTY, regex);
    }

    public static String testdataDir() throws IOException {
        String dir = PropertiesUtil.getKeyValue("datadir");
        if (dir == null || dir.isBlank()) {
            return "/testdata/";
        }
        if (!dir.startsWith("/")) {
            dir = "/" + dir;
        }
        if (!dir.endsWith("/")) {
            dir = dir + "/";
        }
        return dir;
    }

    public static boolean isYes(String key) throws IOException {
        String value = PropertiesUtil.getKeyValue(key);
        if (value == null) {
            return false;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return "y".equals(normalized) || "yes".equals(normalized) || "true".equals(normalized);
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                return value.trim();
            }
        }
        return null;
    }
}
