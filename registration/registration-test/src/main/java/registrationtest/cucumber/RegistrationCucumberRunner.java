package registrationtest.cucumber;

import java.util.ArrayList;
import java.util.List;

import registrationtest.cucumber.config.RegistrationConfig;

/**
 * Runs Cucumber features programmatically from the JavaFX-ready background thread.
 */
public final class RegistrationCucumberRunner {

    private static final org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(RegistrationCucumberRunner.class);

    private RegistrationCucumberRunner() {
    }

    /**
     * @return Cucumber exit status (0 = success)
     */
    public static byte run() {
        try {
            RegistrationConfig.validateRequired();
            RegistrationConfig.bridgeScenarioFilter();
        } catch (Exception e) {
            logger.error("Registration Cucumber config failed", e);
            throw new IllegalStateException(e);
        }

        List<String> args = new ArrayList<>();
        args.add("--glue");
        args.add("registrationtest.cucumber");
        args.add("--plugin");
        args.add("pretty");
        args.add("--plugin");
        args.add("summary");
        args.add("--monochrome");

        String nameFilter = System.getProperty(RegistrationConfig.SCENARIO_FILTER_PROPERTY);
        if (nameFilter != null && !nameFilter.isBlank()) {
            args.add("--name");
            args.add(nameFilter);
        }

        String tags = System.getProperty("cucumber.filter.tags");
        if (tags == null || tags.isBlank()) {
            try {
                tags = registrationtest.utility.PropertiesUtil.getKeyValue("cucumber.filter.tags");
            } catch (Exception ignored) {
                tags = null;
            }
        }
        if (tags != null && !tags.isBlank()) {
            args.add("--tags");
            args.add(tags.trim());
        }

        // Explicit order: onboard before registration flows (same idea as the old 2*/3* JSON prefixes)
        args.add("classpath:features/01-onboard.feature");
        args.add("classpath:features/02-new-registration.feature");
        args.add("classpath:features/03-lost-uin.feature");
        args.add("classpath:features/04-update-uin.feature");
        args.add("classpath:features/05-bio-correction.feature");

        logger.info("Starting Cucumber with args: {}", args);
        return io.cucumber.core.cli.Main.run(args.toArray(new String[0]),
                Thread.currentThread().getContextClassLoader());
    }
}
