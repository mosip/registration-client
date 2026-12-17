package registrationtest.api;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

import org.json.JSONArray;
import org.json.JSONObject;

import io.restassured.RestAssured;
import io.restassured.config.HttpClientConfig;
import io.restassured.config.RestAssuredConfig;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import registrationtest.utility.PropertiesUtil;

/**
 * Reads the additional info request (e.g. BIOMETRIC_CORRECTION) that registration processor creates when it
 * pauses a packet. Prefers the registration status API because qapla Postgres is not reachable over JDBC
 * from this machine. JDBC remains a fallback when the database is available.
 */
public final class AdditionalInfoRequestClient {

    private static final org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(AdditionalInfoRequestClient.class);
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");
    private static final RestAssuredConfig HTTP_CONFIG = RestAssuredConfig.config().httpClient(
            HttpClientConfig.httpClientConfig()
                    .setParam("http.connection.timeout", 30_000)
                    .setParam("http.socket.timeout", 30_000)
                    .setParam("http.connection-manager.timeout", 30_000L));

    private static String cachedToken;

    private AdditionalInfoRequestClient() {
    }

    public static String waitForRequestId(String regId, String process, long timeoutSeconds) throws Exception {
        return waitForRequestId(regId, process, timeoutSeconds, null, null, null);
    }

    public static String waitForRequestId(String regId, String process, long timeoutSeconds,
            MockNotificationListener notifications, String phone, String email) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000;
        while (true) {
            StatusSnapshot snapshot = readStatus(regId);
            if (isExpectedRequestId(regId, process, snapshot.requestId)) {
                return snapshot.requestId;
            }
            String notified = notifications == null ? null : notifications.findRequestId(regId, phone, email);
            if (isExpectedRequestId(regId, process, notified)) {
                logger.info("Captured {} request id from mock notification for {}", process, regId);
                return notified;
            }
            String residentStatus = readResidentStatus(regId);
            String workflow = readWorkflowOutcome(regId);
            if (isFinishedWithoutRequest(workflow)) {
                throw new IllegalStateException("No " + process + " request for " + regId
                        + ". Registration workflow is already " + workflow);
            }
            if (System.currentTimeMillis() > deadline) {
                throw new IllegalStateException("No " + process + " request created for " + regId + " within "
                        + timeoutSeconds + " s. Last registration status: " + snapshot.status
                        + ", resident status: " + residentStatus + ", workflow: " + workflow
                        + ", notifications: " + (notifications == null ? 0 : notifications.messageCount()));
            }
            logger.info("Waiting for {} request for {}. Registration status: {}, resident status: {}, workflow: {}",
                    process, regId, snapshot.status, residentStatus, workflow);
            Thread.sleep(15_000);
        }
    }

    /**
     * Internal registration status search reports PROCESSED while a qapla packet is paused, so only a
     * completed workflow transaction means the processor will not create a correction request.
     */
    private static boolean isFinishedWithoutRequest(String workflow) {
        return "COMPLETE_AS_PROCESSED".equals(workflow) || "COMPLETE_AS_FAILED".equals(workflow)
                || "COMPLETE_AS_REJECTED".equals(workflow);
    }

    /** MOSIP creates the first correction request as {@code <rid>-BIOMETRIC_CORRECTION-1}. */
    private static boolean isExpectedRequestId(String regId, String process, String requestId) {
        if (requestId == null || requestId.isBlank() || regId == null) {
            return false;
        }
        String prefix = regId + "-" + process + "-";
        if (!requestId.startsWith(prefix) || requestId.length() == prefix.length()) {
            return false;
        }
        for (int i = prefix.length(); i < requestId.length(); i++) {
            if (!Character.isDigit(requestId.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static String readResidentStatus(String regId) {
        try {
            String baseUrl = trimSlash(PropertiesUtil.getKeyValue("setup.admin.baseUrl"));
            JSONObject body = new JSONObject()
                    .put("id", "mosip.resident.checkstatus")
                    .put("version", "v1")
                    .put("requesttime", OffsetDateTime.now(ZoneOffset.UTC).format(TIMESTAMP))
                    .put("request", new JSONObject().put("individualId", regId).put("individualIdType", "RID"));
            Response response = RestAssured.given()
                    .config(HTTP_CONFIG)
                    .relaxedHTTPSValidation()
                    .contentType(ContentType.JSON)
                    .body(body.toString())
                    .post(baseUrl + "/resident/v1/rid/check-status");
            JSONObject json = new JSONObject(response.getBody().asString());
            JSONObject resident = json.optJSONObject("response");
            return resident == null ? "UNKNOWN" : resident.optString("ridStatus", "UNKNOWN");
        } catch (Exception e) {
            logger.info("Resident status lookup failed for {}: {}", regId, e.getMessage());
            return "UNKNOWN";
        }
    }

    private static String readWorkflowOutcome(String regId) {
        try {
            String token = token();
            String baseUrl = trimSlash(PropertiesUtil.getKeyValue("setup.admin.baseUrl"));
            Response response = RestAssured.given()
                    .config(HTTP_CONFIG)
                    .relaxedHTTPSValidation()
                    .cookie("Authorization", token)
                    .get(baseUrl + "/registrationprocessor/v1/registrationtransaction/search/" + regId);
            if (response.getStatusCode() == 401) {
                cachedToken = null;
                token = token();
                response = RestAssured.given()
                        .config(HTTP_CONFIG)
                        .relaxedHTTPSValidation()
                        .cookie("Authorization", token)
                        .get(baseUrl + "/registrationprocessor/v1/registrationtransaction/search/" + regId);
            }
            JSONArray rows = new JSONObject(response.getBody().asString()).optJSONArray("response");
            if (rows == null) {
                return "UNKNOWN";
            }
            String outcome = "IN_PROGRESS";
            for (int i = 0; i < rows.length(); i++) {
                String comment = rows.getJSONObject(i).optString("statusComment", "");
                if (comment.contains("packet paused and request additional info")) {
                    outcome = "PAUSED_FOR_ADDITIONAL_INFO";
                } else if (comment.contains("COMPLETE_AS_PROCESSED")) {
                    outcome = "COMPLETE_AS_PROCESSED";
                } else if (comment.contains("COMPLETE_AS_FAILED")) {
                    outcome = "COMPLETE_AS_FAILED";
                } else if (comment.contains("COMPLETE_AS_REJECTED")) {
                    outcome = "COMPLETE_AS_REJECTED";
                }
            }
            return outcome;
        } catch (Exception e) {
            logger.info("Workflow transaction lookup failed for {}: {}", regId, e.getMessage());
            return "UNKNOWN";
        }
    }

    private static StatusSnapshot readStatus(String regId) {
        try {
            StatusSnapshot api = readStatusFromApi(regId);
            if (api != null) {
                return api;
            }
        } catch (Exception e) {
            logger.info("Registration status API lookup failed for {}: {}", regId, e.getMessage());
            cachedToken = null;
        }
        return new StatusSnapshot(findRequestIdFromDb(regId), findRegistrationStatusFromDb(regId));
    }

    private static StatusSnapshot readStatusFromApi(String regId) throws Exception {
        String token = token();
        String baseUrl = trimSlash(PropertiesUtil.getKeyValue("setup.admin.baseUrl"));
        JSONObject body = new JSONObject()
                .put("id", "mosip.registration.status")
                .put("version", "1.0")
                .put("requesttime", OffsetDateTime.now(ZoneOffset.UTC).format(TIMESTAMP))
                .put("request", new JSONArray().put(new JSONObject().put("registrationId", regId)));
        Response response = RestAssured.given()
                .config(HTTP_CONFIG)
                .relaxedHTTPSValidation()
                .contentType(ContentType.JSON)
                .cookie("Authorization", token)
                .body(body.toString())
                .post(baseUrl + "/registrationprocessor/v1/registrationstatus/search");
        if (response.getStatusCode() == 401) {
            cachedToken = null;
            token = token();
            response = RestAssured.given()
                    .config(HTTP_CONFIG)
                    .relaxedHTTPSValidation()
                    .contentType(ContentType.JSON)
                    .cookie("Authorization", token)
                    .body(body.toString())
                    .post(baseUrl + "/registrationprocessor/v1/registrationstatus/search");
        }
        if (response.getStatusCode() < 200 || response.getStatusCode() >= 300) {
            throw new IllegalStateException("Registration status search failed with HTTP " + response.getStatusCode());
        }
        JSONObject json = new JSONObject(response.getBody().asString());
        JSONArray errors = json.optJSONArray("errors");
        if (errors != null && errors.length() > 0) {
            throw new IllegalStateException("Registration status search failed: " + errors);
        }
        JSONArray rows = json.optJSONArray("response");
        if (rows == null || rows.length() == 0) {
            return new StatusSnapshot(null, "NOT_FOUND");
        }
        JSONObject row = rows.getJSONObject(0);
        String requestId = firstNonBlank(row.optString("additionalInfoReqId", null),
                row.optString("additionalInfoRequestId", null));
        String status = row.optString("statusCode", "UNKNOWN");
        logger.info("Registration status for {}: statusCode={}, additionalInfoReqId={}", regId, status, requestId);
        return new StatusSnapshot(blankToNull(requestId), status);
    }

    private static String token() throws Exception {
        if (cachedToken != null && !cachedToken.isBlank()) {
            return cachedToken;
        }
        String baseUrl = trimSlash(PropertiesUtil.getKeyValue("setup.admin.baseUrl"));
        String secret = firstNonBlank(PropertiesUtil.getKeyValue("setup.admin.clientSecret"),
                PropertiesUtil.getKeyValue("mosip_admin_client_secret"),
                System.getenv("mosip_admin_client_secret"));
        JSONObject request = new JSONObject()
                .put("appId", PropertiesUtil.getKeyValue("setup.admin.appId"))
                .put("clientId", PropertiesUtil.getKeyValue("setup.admin.clientId"))
                .put("clientSecret", secret)
                .put("userName", PropertiesUtil.getKeyValue("setup.admin.userName"))
                .put("password", PropertiesUtil.getKeyValue("setup.admin.password"));
        JSONObject body = new JSONObject()
                .put("id", "mosip.internal.authmanager.userpwd")
                .put("version", "1.0")
                .put("requesttime", OffsetDateTime.now(ZoneOffset.UTC).format(TIMESTAMP))
                .put("request", request);
        Response response = RestAssured.given()
                .config(HTTP_CONFIG)
                .relaxedHTTPSValidation()
                .contentType(ContentType.JSON)
                .body(body.toString())
                .post(baseUrl + "/v1/authmanager/authenticate/internal/useridPwd");
        if (response.getStatusCode() < 200 || response.getStatusCode() >= 300) {
            throw new IllegalStateException("Admin authentication failed with HTTP " + response.getStatusCode());
        }
        JSONObject json = new JSONObject(response.getBody().asString());
        JSONObject auth = json.optJSONObject("response");
        if (auth == null || !auth.has("token")) {
            throw new IllegalStateException("Admin authentication failed: " + json.opt("errors"));
        }
        cachedToken = auth.getString("token");
        return cachedToken;
    }

    private static String findRequestIdFromDb(String regId) {
        String sql = "select additional_info_req_id from regprc.additional_info_request"
                + " where reg_id = ? order by timestamp desc limit 1";
        try (Connection c = openDb()) {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, regId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getString(1) : null;
                }
            }
        } catch (Exception e) {
            logger.info("Could not read additional info request from database for {}: {}", regId, e.getMessage());
            return null;
        }
    }

    private static String findRegistrationStatusFromDb(String regId) {
        String sql = "select status_code, reg_stage_name from regprc.registration where reg_id = ?";
        try (Connection c = openDb()) {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, regId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return "NOT_FOUND";
                    }
                    String stage = rs.getString(2);
                    return rs.getString(1) + (stage == null || stage.isBlank() ? "" : " at " + stage);
                }
            }
        } catch (Exception e) {
            logger.info("Could not read registration status from database for {}: {}", regId, e.getMessage());
            return "UNKNOWN";
        }
    }

    private static Connection openDb() throws Exception {
        Connection connection = DriverManager.getConnection(PropertiesUtil.getKeyValue("regprc.db.url"),
                PropertiesUtil.getKeyValue("regprc.db.user"), PropertiesUtil.getKeyValue("postgres-password"));
        connection.setReadOnly(true);
        return connection;
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank() && !"null".equalsIgnoreCase(value)) {
                return value;
            }
        }
        return null;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() || "null".equalsIgnoreCase(value) ? null : value;
    }

    private static String trimSlash(String url) {
        if (url == null) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static final class StatusSnapshot {
        private final String requestId;
        private final String status;

        private StatusSnapshot(String requestId, String status) {
            this.requestId = requestId;
            this.status = status;
        }
    }
}
