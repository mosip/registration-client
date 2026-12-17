package registrationtest.api;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONObject;

import io.restassured.RestAssured;
import io.restassured.response.Response;
import registrationtest.utility.PropertiesUtil;

/**
 * Captures mock SMTP/SMS messages while a low-quality seed packet is processed.
 * Qapla's mock notification service only broadcasts live messages, so the listener
 * must be connected before the seed packet is uploaded.
 */
public final class MockNotificationListener implements AutoCloseable {

    private static final org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(MockNotificationListener.class);
    private static final Pattern REQUEST_ID = Pattern.compile(
            "(\\d{20,29}-[A-Za-z0-9_]+-\\d+)");

    private final List<String> messages = new ArrayList<>();
    private WebSocket socket;
    private volatile boolean connected;

    private MockNotificationListener() {
    }

    public static MockNotificationListener start() {
        MockNotificationListener listener = new MockNotificationListener();
        try {
            listener.connect();
        } catch (Exception e) {
            logger.info("Mock notification listener did not connect: {}", e.getMessage());
        }
        return listener;
    }

    public synchronized String findRequestId(String registrationId, String phone, String email) {
        if (!connected) {
            try {
                connect();
            } catch (Exception e) {
                logger.info("Mock notification listener reconnect failed: {}", e.getMessage());
            }
        }
        for (int i = messages.size() - 1; i >= 0; i--) {
            String message = messages.get(i);
            if (!matchesRecipient(message, registrationId, phone, email)) {
                continue;
            }
            String requestId = extractRequestId(message, registrationId);
            if (requestId != null) {
                return requestId;
            }
        }
        return null;
    }

    public synchronized int messageCount() {
        return messages.size();
    }

    @Override
    public void close() {
        WebSocket current = socket;
        socket = null;
        if (current != null) {
            current.sendClose(WebSocket.NORMAL_CLOSURE, "done");
        }
    }

    private void connect() throws Exception {
        String smtpBase = smtpBaseUrl();
        Response config = RestAssured.given().relaxedHTTPSValidation().get(smtpBase + "/config");
        if (config.getStatusCode() < 200 || config.getStatusCode() >= 300) {
            throw new IllegalStateException("Mock SMTP config failed with HTTP " + config.getStatusCode());
        }
        JSONObject json = new JSONObject(config.getBody().asString());
        String protocol = json.optString("wsProtocol", "wss");
        String port = json.optString("wsPort", "443");
        String basePath = json.optString("basePath", "/mocksmtp/websocket");
        URI smtpUri = URI.create(smtpBase);
        String host = smtpUri.getHost();
        String wsUrl = protocol + "://" + host + ("443".equals(port) || "80".equals(port) ? "" : ":" + port) + basePath;
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
        connected = false;
        socket = client.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(20))
                .buildAsync(URI.create(wsUrl), new WebSocket.Listener() {
                    private final StringBuilder partial = new StringBuilder();

                    @Override
                    public void onOpen(WebSocket webSocket) {
                        connected = true;
                        webSocket.request(1);
                    }

                    @Override
                    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                        partial.append(data);
                        if (last) {
                            String message = partial.toString();
                            partial.setLength(0);
                            synchronized (MockNotificationListener.this) {
                                messages.add(message);
                            }
                            logger.info("Mock notification received ({} chars)", message.length());
                        }
                        webSocket.request(1);
                        return null;
                    }

                    @Override
                    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                        connected = false;
                        return null;
                    }

                    @Override
                    public void onError(WebSocket webSocket, Throwable error) {
                        connected = false;
                        logger.info("Mock notification listener error: {}", error.getMessage());
                    }
                }).join();
        connected = true;
        logger.info("Mock notification listener connected to {}", wsUrl);
    }

    private static String smtpBaseUrl() throws Exception {
        String configured = PropertiesUtil.getKeyValue("bioCorrection.smtpUrl");
        if (configured != null && !configured.isBlank()) {
            return trimSlash(configured.trim());
        }
        String api = PropertiesUtil.getKeyValue("setup.admin.baseUrl");
        URI uri = URI.create(api);
        String host = uri.getHost();
        if (host != null && host.startsWith("api-internal.")) {
            host = "smtp." + host.substring("api-internal.".length());
        }
        return uri.getScheme() + "://" + host;
    }

    private static boolean matchesRecipient(String message, String registrationId, String phone, String email) {
        String text = message == null ? "" : message;
        if (registrationId != null && text.contains(registrationId)) {
            return true;
        }
        if (phone != null && !phone.isBlank() && text.contains(phone)) {
            return true;
        }
        return email != null && !email.isBlank() && text.toLowerCase().contains(email.toLowerCase());
    }

    private static String extractRequestId(String message, String registrationId) {
        if (registrationId != null && !registrationId.isBlank()) {
            Matcher exact = Pattern.compile(Pattern.quote(registrationId) + "-[A-Za-z0-9_]+-\\d+").matcher(message);
            if (exact.find()) {
                return exact.group();
            }
        }
        int labeled = message.toLowerCase().indexOf("additionalinforequestid");
        if (labeled >= 0) {
            Matcher requestId = REQUEST_ID.matcher(message.substring(labeled));
            if (requestId.find()) {
                return requestId.group(1);
            }
        }
        return null;
    }

    private static String trimSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
