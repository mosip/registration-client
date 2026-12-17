package registrationtest.cucumber.testdata;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

import registrationtest.cucumber.ScenarioFlowState;
import registrationtest.utility.JsonUtil;

/**
 * Builds / overlays the identity JSON object that {@code DemographicPage.screensFlow} expects,
 * using values declared in the feature file.
 */
public final class IdentityPayloadBuilder {

    private IdentityPayloadBuilder() {
    }

    public static void startFromTemplate(String templateCaseName) throws Exception {
        String json = JsonUtil.withFullNameFromParts(ScenarioDataLoader.loadCaseJson(templateCaseName));
        JSONObject root = new JSONObject(json);
        JSONObject identity = root.getJSONObject("identity");
        ScenarioFlowState state = ScenarioFlowState.get();
        state.setIdentity(identity);
        if (identity.has("process")) {
            state.setProcess(identity.getString("process"));
        }
        if (identity.has("ageGroup")) {
            state.setAgeGroup(identity.getString("ageGroup"));
        }
        if (identity.has("preferredLang")) {
            state.setPreferredLang(identity.getString("preferredLang"));
        }
        // Headless Monocle often has no #webView; keep slip checks to RID presence via template HTML.
        identity.put("previewTests", new JSONArray(List.of("applicationId")));
        identity.put("ackTests", new JSONArray(List.of("applicationId")));
        identity.put("verifyPreviewEdit", "N");
    }

    public static void startFresh(String process, String ageGroup) {
        ScenarioFlowState state = ScenarioFlowState.get();
        JSONObject identity = new JSONObject();
        identity.put("process", process);
        identity.put("ageGroup", ageGroup);
        identity.put("preferredLang", state.getPreferredLang());
        identity.put("consent", "Y");
        // Avoid WebView-only checks under headless Monocle (no #webView in scene).
        identity.put("previewTests", new JSONArray(List.of("applicationId")));
        identity.put("ackTests", new JSONArray(List.of("applicationId")));
        identity.put("verifyPreviewEdit", "N");
        identity.put("profile", "Default");
        identity.put("score1", "90");
        identity.put("score2", "20");
        identity.put("score3", "90");
        identity.put("score4", "90");
        state.setProcess(process);
        state.setAgeGroup(ageGroup);
        state.setIdentity(identity);
    }

    public static void applyControlFields(Map<String, String> data) {
        JSONObject identity = ScenarioFlowState.get().getIdentity();
        for (Map.Entry<String, String> entry : data.entrySet()) {
            String key = entry.getKey().trim();
            String value = entry.getValue() == null ? "" : entry.getValue().trim();
            switch (key) {
            case "process":
                identity.put("process", value);
                ScenarioFlowState.get().setProcess(value);
                break;
            case "ageGroup":
                identity.put("ageGroup", value);
                ScenarioFlowState.get().setAgeGroup(value);
                break;
            case "preferredLang":
                identity.put("preferredLang", value);
                ScenarioFlowState.get().setPreferredLang(value);
                break;
            case "profile":
            case "score1":
            case "score2":
            case "score3":
            case "score4":
            case "UIN":
            case "consent":
            case "verifyPreviewEdit":
            case "additionalInfoRequestId":
                identity.put(key, value);
                break;
            default:
                identity.put(key, value);
            }
        }
    }

    public static void applyDemographics(Map<String, String> data) {
        JSONObject identity = ScenarioFlowState.get().getIdentity();
        ScenarioFlowState.get().getDemographicOverrides().putAll(data);
        for (Map.Entry<String, String> entry : data.entrySet()) {
            String key = entry.getKey().trim();
            String value = entry.getValue() == null ? "" : entry.getValue().trim();
            if (isSimpleScalar(key)) {
                identity.put(key, value);
            } else {
                putEngPrimary(identity, key, value);
            }
        }
    }

    public static void applyDocuments(List<String> documentCodes) {
        ScenarioFlowState.get().getIdentity().put("documentUploadAttributes", new JSONArray(documentCodes));
    }

    public static void applyDocumentTypes(Map<String, String> proofTypeByCode) {
        JSONObject identity = ScenarioFlowState.get().getIdentity();
        for (Map.Entry<String, String> entry : proofTypeByCode.entrySet()) {
            String code = entry.getKey().trim().toUpperCase();
            String type = entry.getValue().trim();
            String field = switch (code) {
            case "POB" -> "proofOfDateOfBirth";
            case "POA" -> "proofOfAddress";
            case "POI" -> "proofOfIdentity";
            case "POR" -> "proofOfRelationship";
            case "POC" -> "proofOfConsent";
            default -> null;
            };
            if (field != null) {
                putEngPrimary(identity, field, type);
            }
        }
    }

    public static void applyBioAttributes(List<String> attributes) {
        ScenarioFlowState.get().getIdentity().put("bioAttributes", new JSONArray(attributes));
    }

    public static void applyBioExceptions(List<String> attributes) {
        ScenarioFlowState.get().getIdentity().put("bioExceptionAttributes", new JSONArray(attributes));
    }

    public static void applyBioAuthAttributes(List<String> attributes) {
        ScenarioFlowState.get().getIdentity().put("bioAuthAttributes", new JSONArray(attributes));
    }

    public static void applyUpdateAttributes(List<String> attributes) {
        ScenarioFlowState.get().getIdentity().put("updateUINAttributes", new JSONArray(attributes));
    }

    public static void applyMockMdsScores(Map<String, String> scores) {
        JSONObject identity = ScenarioFlowState.get().getIdentity();
        for (Map.Entry<String, String> entry : scores.entrySet()) {
            identity.put(entry.getKey().trim(), entry.getValue().trim());
        }
    }

    public static List<String> csv(String raw) {
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private static boolean isSimpleScalar(String key) {
        return switch (key) {
        case "dateOfBirth", "phone", "email", "postalCode", "referenceIdentityNumber", "yearOfBirth", "monthOfBirth",
                "dayOfBirth", "birthCertificateNumber", "civilRegistryNumber", "passportNumber",
                "referenceCNIENumber", "referenceResidencyNumber", "introducerRID1", "introducerUIN1", "UIN" -> true;
        default -> false;
        };
    }

    private static void putEngPrimary(JSONObject identity, String key, String engValue) {
        JSONArray arr;
        if (identity.has(key) && identity.get(key) instanceof JSONArray) {
            arr = identity.getJSONArray(key);
            boolean updated = false;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.getJSONObject(i);
                if ("eng".equalsIgnoreCase(item.optString("language"))) {
                    item.put("value", engValue);
                    updated = true;
                }
            }
            if (!updated) {
                JSONObject eng = new JSONObject();
                eng.put("language", "eng");
                eng.put("value", engValue);
                arr.put(eng);
            }
        } else {
            arr = new JSONArray();
            JSONObject eng = new JSONObject();
            eng.put("language", "eng");
            eng.put("value", engValue);
            arr.put(eng);
            // Keep multilingual screens happy when no template was loaded
            JSONObject ara = new JSONObject();
            ara.put("language", "ara");
            ara.put("value", engValue);
            arr.put(ara);
            JSONObject fra = new JSONObject();
            fra.put("language", "fra");
            fra.put("value", engValue);
            arr.put(fra);
        }
        identity.put(key, arr);
    }
}
