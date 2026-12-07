package registrationtest.report;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.ITestResult;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Listeners;
import org.testng.annotations.Test;

import io.mosip.testrig.uitestrig.reporting.UiAutomationReportSupport;

/**
 * Replays recorded registration scenarios as TestNG results so
 * {@code io.mosip.testrig.apirig.report.EmailableReport} builds the HTML.
 */
@Listeners(RegistrationScenarioReportTest.TimingListener.class)
public class RegistrationScenarioReportTest {

    @DataProvider(name = "scenarios")
    public Object[][] scenarios() throws Exception {
        JSONArray results = new JSONArray(Files.readString(ScenarioResults.FILE, StandardCharsets.UTF_8));
        Object[][] rows = new Object[results.length()][1];
        for (int i = 0; i < results.length(); i++) {
            rows[i][0] = results.getJSONObject(i);
        }
        return rows;
    }

    @Test(dataProvider = "scenarios")
    public void scenario(JSONObject result) {
        JSONArray steps = result.optJSONArray("steps");
        if (steps != null) {
            String day = DAY.format(Instant.ofEpochMilli(result.optLong("start")).atZone(ZoneId.systemDefault()));
            Set<String> shownMinutes = new HashSet<>();
            for (int i = 0; i < steps.length(); i++) {
                String line = steps.optString(i);
                int split = line.indexOf(' ');
                String when = split > 0 ? line.substring(0, split) : "";
                String detail = split > 0 ? line.substring(split + 1) : line;
                String name = when.isEmpty() ? detail : when + " " + detail;
                UiAutomationReportSupport.logStep(i + 1, name, StepDescriptions.describe(line),
                        screenshot(day, when, shownMinutes));
            }
        }
        String status = result.optString("status", "PASS");
        String message = result.optString("message", "");
        if ("FAIL".equalsIgnoreCase(status)) {
            throw new AssertionError(message.isEmpty() ? result.optString("name") : message);
        }
        if ("SKIP".equalsIgnoreCase(status)) {
            throw new SkipException(message.isEmpty() ? result.optString("name") : message);
        }
    }

    /**
     * WaitsUtil.capture writes one snapshot per minute (snapshotyyyyMMddHHmm.jpg). The first step
     * of each minute gets that image.
     */
    private static Path screenshot(String day, String when, Set<String> shownMinutes) {
        if (when.length() < 5) {
            return null;
        }
        String minute = when.substring(0, 5).replace(":", "");
        if (!shownMinutes.add(minute)) {
            return null;
        }
        Path file = SNAPSHOTS.resolve("snapshot" + day + minute + ".jpg");
        return Files.isRegularFile(file) ? file : null;
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final Path SNAPSHOTS = Path.of(System.getProperty("user.dir"), "snapshot");

    public static class TimingListener implements org.testng.ITestListener {
        @Override
        public void onTestStart(ITestResult result) {
            apply(result);
        }

        @Override
        public void onTestSuccess(ITestResult result) {
            apply(result);
        }

        @Override
        public void onTestFailure(ITestResult result) {
            apply(result);
        }

        @Override
        public void onTestSkipped(ITestResult result) {
            apply(result);
        }

        private void apply(ITestResult result) {
            if (result.getParameters() == null || result.getParameters().length == 0
                    || !(result.getParameters()[0] instanceof JSONObject)) {
                return;
            }
            JSONObject row = (JSONObject) result.getParameters()[0];
            result.setAttribute("TestCaseName", row.optString("name"));
            UiAutomationReportSupport.applyTiming(result, row.optLong("start"), row.optLong("end"));
        }
    }
}
