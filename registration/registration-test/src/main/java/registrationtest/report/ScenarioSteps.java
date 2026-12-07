package registrationtest.report;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Adds each scenario's UI actions to {@link ScenarioResults#FILE} from the automation log,
 * so the emailable report shows clicks and typed values, not only the scenario name.
 */
public final class ScenarioSteps {

    private static final Pattern LINE = Pattern.compile(
            "^(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2},\\d{3}) (INFO|ERROR) \\[[^\\]]+\\] (\\S+) : (.*)$");
    private static final Pattern KEEP = Pattern.compile(
            "click|setUser|setPassword|setText|ERROR|Exception|Sync|RID|Result:|Scenario|alert|onboard"
                    + "|password authentication|FATAL|screenshot|POE document|preRegistrationId|biometrics retained",
            Pattern.CASE_INSENSITIVE);
    private static final List<String> NOISE = List.of("Constructor", "Order1", "Order2", "Order3", "Order4",
            "Order5", "jsonFromSchema", "readJsonFileText");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss,SSS");
    private static final int MAX_MESSAGE = 280;

    private ScenarioSteps() {
    }

    public static void fill(Path results, Path logDir) {
        try {
            if (!Files.isRegularFile(results) || !Files.isDirectory(logDir)) {
                return;
            }
            List<Long> times = new ArrayList<>();
            List<String> texts = new ArrayList<>();
            for (Path log : automationLogs(logDir)) {
                for (String line : Files.readAllLines(log, StandardCharsets.UTF_8)) {
                    Matcher match = LINE.matcher(line.trim());
                    if (!match.matches() || isNoise(match.group(3), match.group(4))) {
                        continue;
                    }
                    long when = LocalDateTime.parse(match.group(1), STAMP)
                            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                    String logger = match.group(3).substring(match.group(3).lastIndexOf('.') + 1);
                    times.add(when);
                    texts.add(match.group(1).substring(11, 19) + " " + match.group(2) + " " + logger + ": "
                            + match.group(4));
                }
            }
            JSONArray rows = new JSONArray(Files.readString(results, StandardCharsets.UTF_8));
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                if (row.has("steps")) {
                    continue;
                }
                long start = row.optLong("start");
                long end = row.optLong("end");
                JSONArray steps = new JSONArray();
                for (int j = 0; j < texts.size(); j++) {
                    long when = times.get(j);
                    if (when >= start && when <= end && KEEP.matcher(texts.get(j)).find()) {
                        steps.put(texts.get(j));
                    }
                }
                if (!row.optString("message").isEmpty()) {
                    steps.put("Result: " + row.optString("message"));
                }
                row.put("steps", steps);
            }
            Files.writeString(results, rows.toString(2), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            // The report is still generated with scenario names and results only.
        }
    }

    private static boolean isNoise(String logger, String message) {
        if (message.length() > MAX_MESSAGE) {
            return true;
        }
        for (String token : NOISE) {
            if (message.contains(token) || logger.contains(token)) {
                return true;
            }
        }
        return false;
    }

    /** Rolled files first (AutomationLogs-10 is oldest), then the active log. */
    private static List<Path> automationLogs(Path logDir) throws java.io.IOException {
        try (Stream<Path> files = Files.list(logDir)) {
            return files.filter(path -> path.getFileName().toString().matches("AutomationLogs(-\\d+)?\\.log"))
                    .sorted(Comparator.comparingInt(ScenarioSteps::rollIndex).reversed())
                    .toList();
        }
    }

    private static int rollIndex(Path log) {
        Matcher match = Pattern.compile("AutomationLogs-(\\d+)\\.log").matcher(log.getFileName().toString());
        return match.matches() ? Integer.parseInt(match.group(1)) : 0;
    }
}
