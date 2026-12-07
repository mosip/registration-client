package registrationtest.report;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Stream;

import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.TestNG;
import org.testng.xml.XmlClass;
import org.testng.xml.XmlSuite;
import org.testng.xml.XmlTest;

import io.mosip.testrig.apirig.report.EmailableReport;
import io.mosip.testrig.uitestrig.reporting.UiAutomationReportSupport;
import io.mosip.testrig.apirig.testrunner.BaseTestCase;
import io.mosip.testrig.apirig.utils.ConfigManager;

/**
 * Runs on the setup classpath (apitest-commons), not inside the JavaFX client.
 * The HTML is produced only by {@link EmailableReport#generateReport}.
 */
public class EmailableReportLauncher {

    public static void main(String[] args) {
        BaseTestCase.currentModule = "registration-test";
        BaseTestCase.environment = "registration-client";
        BaseTestCase.testLevel = "ui";
        System.setProperty("emailable.report2.name", "emailable-report.html");
        System.setProperty("testng.outpur.dir", "report");
        // ConfigManager.init NPEs on env.endpoint while rewriting Kernel.properties URLs.
        if (System.getProperty("env.endpoint") == null || System.getProperty("env.endpoint").isBlank()) {
            String host = System.getProperty("mosip.hostname", "localhost");
            System.setProperty("env.endpoint", host.startsWith("http") ? host : "https://" + host);
        }
        if (System.getProperty("env.keycloak") == null || System.getProperty("env.keycloak").isBlank()) {
            System.setProperty("env.keycloak", System.getProperty("env.endpoint"));
        }
        ConfigManager.init(new HashMap<>());
        ScenarioSteps.fill(ScenarioResults.FILE, Path.of("logs"));

        XmlSuite suite = new XmlSuite();
        suite.setName("registration-test");
        XmlTest test = new XmlTest(suite);
        test.setName("Registration Client");
        test.setXmlClasses(List.of(new XmlClass(RegistrationScenarioReportTest.class)));

        TestNG testng = new TestNG();
        testng.setXmlSuites(List.of(suite));
        testng.setUseDefaultListeners(false);
        testng.setOutputDirectory("report");
        testng.addListener(new EmailableReport());
        testng.run();
        adaptUiReport();
    }

    /**
     * Commons UI adaptation. API suites never call this.
     */
    private static void adaptUiReport() {
        try {
            Path reportDir = Path.of("report");
            if (!Files.isDirectory(reportDir)) {
                return;
            }
            Path report;
            try (Stream<Path> files = Files.list(reportDir)) {
                report = files.filter(path -> path.getFileName().toString().startsWith("emailable"))
                        .filter(path -> path.getFileName().toString().endsWith(".html"))
                        .max(Comparator.comparingLong(path -> path.toFile().lastModified()))
                        .orElse(null);
            }
            if (report == null) {
                return;
            }
            List<String> order = List.of();
            Long duration = null;
            Path results = reportDir.resolve("registration-results.json");
            if (Files.isRegularFile(results)) {
                JSONArray rows = new JSONArray(Files.readString(results));
                order = new java.util.ArrayList<>();
                long start = Long.MAX_VALUE;
                long end = 0;
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject row = rows.getJSONObject(i);
                    order.add(row.optString("name"));
                    start = Math.min(start, row.optLong("start"));
                    end = Math.max(end, row.optLong("end"));
                }
                if (end >= start && start > 0) {
                    duration = end - start;
                }
            }
            UiAutomationReportSupport.adaptReport(report, order, duration);
        } catch (Exception ignored) {
            // The commons HTML is still written when the UI adaptation cannot be applied.
        }
    }
}
