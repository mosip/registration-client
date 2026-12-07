package registrationtest.report;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Scenario outcomes written by the JavaFX runner. A separate process feeds this
 * file to TestNG so apitest-commons {@code EmailableReport} can render it.
 */
public final class ScenarioResults {

    public static final Path FILE = Paths.get(System.getProperty("user.dir"), "report", "registration-results.json");

    private ScenarioResults() {
    }

    public static void begin() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, "[]", StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Could not reset " + FILE, e);
        }
    }

    public static void record(String name, String status, String message, long startMillis, long endMillis) {
        try {
            JSONArray results = new JSONArray(Files.readString(FILE, StandardCharsets.UTF_8));
            JSONObject row = new JSONObject();
            row.put("name", name);
            row.put("status", status);
            row.put("message", message == null ? "" : message);
            row.put("start", startMillis);
            row.put("end", endMillis);
            results.put(row);
            Files.writeString(FILE, results.toString(2), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Could not record scenario " + name, e);
        }
    }
}
