package registrationtest.cucumber.steps;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.aventstack.extentreports.Status;

import io.cucumber.datatable.DataTable;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import registrationtest.cucumber.RegistrationContext;
import registrationtest.cucumber.ScenarioFlowState;
import registrationtest.cucumber.testdata.IdentityPayloadBuilder;
import registrationtest.pages.AuthenticationPage;
import registrationtest.pages.EodApprovalPage;
import registrationtest.pages.HomePage;
import registrationtest.pages.UploadPacketPage;
import registrationtest.utility.ExtentReportUtil;
import registrationtest.utility.PropertiesUtil;
import registrationtest.utility.WaitsUtil;

public class RegistrationFlowSteps {

    private static final org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(RegistrationFlowSteps.class);

    private ScenarioFlowState state() {
        return ScenarioFlowState.get();
    }

    @Given("the registration client is ready")
    public void theRegistrationClientIsReady() {
        assertTrue(RegistrationContext.isReady(), "JavaFX registration client / FxRobot is not ready");
        state().ensureUiHelpers();
    }

    @Given("the scenario is labeled {string}")
    public void theScenarioIsLabeled(String label) {
        state().setCaseLabel(label);
    }

    @Given("operator login data from config")
    public void operatorLoginDataFromConfig() throws Exception {
        state().setOperatorUserId(requireConfig("operatorId"));
        state().setOperatorPassword(requireConfig("operatorPwd"));
        info("Operator login from config userId=" + state().getOperatorUserId());
    }

    @Given("supervisor login data from config")
    public void supervisorLoginDataFromConfig() throws Exception {
        state().setSupervisorUserId(requireConfig("supervisorUserid"));
        state().setSupervisorPassword(requireConfig("supervisorUserpwd"));
        info("Supervisor login from config userId=" + state().getSupervisorUserId());
    }

    @Given("reviewer login data from config")
    public void reviewerLoginDataFromConfig() throws Exception {
        state().setReviewerUserId(requireConfig("reviewerUserid"));
        state().setReviewerPassword(requireConfig("reviewerpwd"));
        info("Reviewer login from config userId=" + state().getReviewerUserId());
    }

    @Given("registration control data from config")
    public void registrationControlDataFromConfig() throws Exception {
        Map<String, String> data = new LinkedHashMap<>();
        data.put("preferredLang", requireConfig("appLanguage"));
        IdentityPayloadBuilder.applyControlFields(data);
        info("preferredLang from config appLanguage=" + data.get("preferredLang"));
    }

    @Given("UIN from config")
    public void uinFromConfig() throws Exception {
        String uin = requireConfig("test.uin");
        state().getIdentity().put("UIN", uin);
        info("UIN from config test.uin=" + uin);
    }

    @Given("operator login data:")
    public void operatorLoginData(DataTable table) {
        Map<String, String> data = asMap(table);
        state().setOperatorUserId(required(data, "userId"));
        state().setOperatorPassword(required(data, "password"));
    }

    @Given("supervisor login data:")
    public void supervisorLoginData(DataTable table) {
        Map<String, String> data = asMap(table);
        state().setSupervisorUserId(required(data, "userId"));
        state().setSupervisorPassword(required(data, "password"));
    }

    @Given("reviewer login data:")
    public void reviewerLoginData(DataTable table) {
        Map<String, String> data = asMap(table);
        state().setReviewerUserId(required(data, "userId"));
        state().setReviewerPassword(required(data, "password"));
    }

    @Given("identity data starts from template {string}")
    public void identityDataStartsFromTemplate(String template) throws Exception {
        IdentityPayloadBuilder.startFromTemplate(template);
    }

    @Given("a fresh identity for process {string} and age group {string}")
    public void aFreshIdentityForProcessAndAgeGroup(String process, String ageGroup) {
        IdentityPayloadBuilder.startFresh(process, ageGroup);
    }

    @Given("registration control data:")
    public void registrationControlData(DataTable table) {
        IdentityPayloadBuilder.applyControlFields(asMap(table));
    }

    @Given("applicant demographic data:")
    public void applicantDemographicData(DataTable table) {
        IdentityPayloadBuilder.applyDemographics(asMap(table));
    }

    @Given("documents to upload:")
    public void documentsToUpload(DataTable table) {
        List<String> codes = new ArrayList<>();
        Map<String, String> types = new LinkedHashMap<>();
        for (Map<String, String> row : table.asMaps()) {
            String code = first(row, "code", "document");
            String type = first(row, "type", "proofType");
            assertNotNull(code, "documents table needs a code/document column");
            codes.add(code.trim());
            if (type != null && !type.isBlank()) {
                types.put(code.trim(), type.trim());
            }
        }
        IdentityPayloadBuilder.applyDocuments(codes);
        if (!types.isEmpty()) {
            IdentityPayloadBuilder.applyDocumentTypes(types);
        }
    }

    @Given("biometrics to capture:")
    public void biometricsToCapture(DataTable table) {
        List<String> attrs = new ArrayList<>();
        for (List<String> row : table.asLists()) {
            if (row == null || row.isEmpty()) {
                continue;
            }
            String first = row.get(0) == null ? "" : row.get(0).trim();
            if (first.isEmpty() || first.equalsIgnoreCase("modality") || first.equalsIgnoreCase("attribute")) {
                continue;
            }
            attrs.add(first);
        }
        IdentityPayloadBuilder.applyBioAttributes(attrs);
    }

    @Given("biometric exceptions:")
    public void biometricExceptions(DataTable table) {
        List<String> attrs = new ArrayList<>();
        for (List<String> row : table.asLists()) {
            if (row == null || row.isEmpty()) {
                continue;
            }
            String first = row.get(0) == null ? "" : row.get(0).trim();
            if (first.isEmpty() || first.equalsIgnoreCase("modality") || first.equalsIgnoreCase("attribute")) {
                continue;
            }
            attrs.add(first);
        }
        IdentityPayloadBuilder.applyBioExceptions(attrs);
    }

    @Given("biometric auth attributes:")
    public void biometricAuthAttributes(DataTable table) {
        List<String> attrs = new ArrayList<>();
        for (List<String> row : table.asLists()) {
            if (row == null || row.isEmpty()) {
                continue;
            }
            String first = row.get(0) == null ? "" : row.get(0).trim();
            if (first.isEmpty() || first.equalsIgnoreCase("modality") || first.equalsIgnoreCase("attribute")) {
                continue;
            }
            attrs.add(first);
        }
        IdentityPayloadBuilder.applyBioAuthAttributes(attrs);
    }

    @Given("update UIN attributes:")
    public void updateUinAttributes(DataTable table) {
        List<String> attrs = new ArrayList<>();
        for (List<String> row : table.asLists()) {
            if (row == null || row.isEmpty()) {
                continue;
            }
            String first = row.get(0) == null ? "" : row.get(0).trim();
            if (first.isEmpty() || first.equalsIgnoreCase("attribute")) {
                continue;
            }
            attrs.add(first);
        }
        IdentityPayloadBuilder.applyUpdateAttributes(attrs);
    }

    @Given("Mock MDS profile and scores:")
    public void mockMdsProfileAndScores(DataTable table) {
        IdentityPayloadBuilder.applyMockMdsScores(asMap(table));
    }

    @When("the operator opens the login screen")
    public void theOperatorOpensTheLoginScreen() throws Exception {
        state().ensureUiHelpers();
        state().getButtons().clickcancelBtn();
        state().getLoginPage().loadLoginScene(state().stage());
        info("Login screen loaded");
    }

    @When("the operator selects the application language")
    public void theOperatorSelectsTheApplicationLanguage() throws Exception {
        if ("Y".equalsIgnoreCase(PropertiesUtil.getKeyValue("multilang"))) {
            state().getLoginPage().selectAppLang();
            state().getButtons().clickcancelBtn();
            info("Application language selected from config appLanguage");
        }
    }

    @When("the operator logs in with the operator login data")
    public void theOperatorLogsInWithTheOperatorLoginData() throws Exception {
        assertNotNull(state().getOperatorUserId(), "operator login data was not set in the feature");
        assertNotNull(state().getOperatorPassword(), "operator password was not set in the feature");
        state().getLoginPage().setUserId(state().getOperatorUserId());
        HomePage home = state().getLoginPage().setPassword(state().getOperatorPassword());
        state().setHomePage(home);
        home.clickHomeImg();
        info("Operator logged in as userId=" + state().getOperatorUserId());
    }

    @When("the operator synchronizes master data")
    public void theOperatorSynchronizesMasterData() throws Exception {
        if ("Y".equalsIgnoreCase(PropertiesUtil.getKeyValue("sync"))) {
            state().getHomePage().clickSynchronizeData();
            info("Master data sync triggered");
        }
    }

    @When("the operator starts a new registration")
    public void theOperatorStartsANewRegistration() {
        state().setDemographicPage(state().getHomePage().clickNewRegistration());
        info("Started New registration");
    }

    @When("the operator starts a lost UIN registration")
    public void theOperatorStartsALostUinRegistration() {
        state().setDemographicPage(state().getHomePage().clicklostUINImage());
        info("Started Lost UIN registration");
    }

    @When("the operator starts an update UIN registration for UIN {string}")
    public void theOperatorStartsAnUpdateUinRegistrationForUin(String uin) throws Exception {
        startUpdateUin(uin);
    }

    @When("the operator starts an update UIN registration using UIN from config")
    public void theOperatorStartsAnUpdateUinRegistrationUsingUinFromConfig() throws Exception {
        startUpdateUin(requireConfig("test.uin"));
    }

    private void startUpdateUin(String uin) throws Exception {
        state().getHomePage().clickuinUpdateImage();
        if ("Y".equalsIgnoreCase(PropertiesUtil.getKeyValue("multilang"))) {
            state().getSelectLanguagePage().selectLang();
            state().getButtons().clicksubmitBtn();
        }
        registrationtest.pages.UpdatePage updatePage = new registrationtest.pages.UpdatePage(state().robot());
        updatePage.enterUinId(uin);
        state().getIdentity().put("UIN", uin);
        updatePage.selectRadioButton(state().robot(), state().identityJson());
        state().getButtons().clickContinueBtn();
        state().setDemographicPage(new registrationtest.pages.DemographicPage(state().robot()));
        info("Started Update UIN registration for UIN=" + uin);
    }

    @When("the operator selects registration languages")
    public void theOperatorSelectsRegistrationLanguages() throws Exception {
        if ("Y".equalsIgnoreCase(PropertiesUtil.getKeyValue("multilang"))) {
            state().getSelectLanguagePage().selectLang();
            state().getButtons().verifySubmitButtonEnabled();
            state().getButtons().clicksubmitBtn();
            info("Registration languages selected");
        }
    }

    @When("the operator fills demographics documents and biometrics from the feature data")
    public void theOperatorFillsDemographicsDocumentsAndBiometricsFromTheFeatureData() {
        try {
            String json = state().identityJson();
            logger.info("Identity payload for screensFlow: {}", json);
            info("Filling demographics / documents / biometrics for process=" + state().getProcess()
                    + " ageGroup=" + state().getAgeGroup());
            state().setWebViewDocument(state().getDemographicPage().screensFlow(json, state().getProcess(),
                    state().getAgeGroup()));
            state().getButtons().clickNextBtn();
        } catch (Throwable t) {
            captureFailure(t);
            throw wrap(t);
        }
    }

    @When("the operator accepts the registration preview")
    public void theOperatorAcceptsTheRegistrationPreview() {
        try {
            state().setPreviewRid(state().getWebViewDocument().acceptPreview(state().getProcess()));
            state().getWebViewDocument().verifyPreviewScreen(state().identityJson(), state().getProcess(),
                    state().getAgeGroup(), state().getPreviewRid());
            state().getButtons().clickNextBtn();
            assertNotNull(state().getPreviewRid());
            assertNotNull(state().getPreviewRid().rid);
            assertFalse(state().getPreviewRid().rid.trim().isEmpty(), "Preview RID was empty");
            info("Preview accepted, RID=" + state().getPreviewRid().rid);
        } catch (Throwable t) {
            captureFailure(t);
            throw wrap(t);
        }
    }

    @When("the operator authenticates the packet with operator login data")
    public void theOperatorAuthenticatesThePacketWithOperatorLoginData() {
        try {
            AuthenticationPage auth = state().getAuthenticationPage();
            auth.enterUserName(state().getOperatorUserId());
            auth.enterPassword(state().getOperatorPassword());
            state().getButtons().clickAuthenticateBtn();
            String nextScreen = auth.waitForScreenAfterOperatorAuth();
            info("Packet authenticated by operator userId=" + state().getOperatorUserId()
                    + ", next screen=" + nextScreen);
        } catch (Throwable t) {
            captureFailure(t);
            throw wrap(t);
        }
    }

    @When("the reviewer authenticates the packet with reviewer login data")
    public void theReviewerAuthenticatesThePacketWithReviewerLoginData() {
        try {
            assertNotNull(state().getReviewerUserId(), "reviewer login data was not set in the feature");
            AuthenticationPage auth = state().getAuthenticationPage();
            if (!new WaitsUtil(state().robot()).isAuthPasswordVisible() && auth.isAcknowledgementVisible()) {
                throw new RuntimeException(
                        "Reviewer authentication screen was not shown; acknowledgement is already visible");
            }
            auth.enterUserName(state().getReviewerUserId());
            auth.enterPassword(state().getReviewerPassword());
            state().getButtons().clickAuthenticateBtn();
            info("Packet authenticated by reviewer userId=" + state().getReviewerUserId());
        } catch (Throwable t) {
            captureFailure(t);
            throw wrap(t);
        }
    }

    @When("the operator views the acknowledgement")
    public void theOperatorViewsTheAcknowledgement() {
        try {
            state().setAckRid(state().getWebViewDocument().getacknowledgement(state().getProcess()));
            state().getWebViewDocument().verifyAcknowledgementScreen(state().identityJson(), state().getProcess(),
                    state().getAgeGroup(), state().getAckRid());
            state().getHomePage().clickHomeImg();
            info("Acknowledgement viewed, RID=" + (state().getAckRid() == null ? null : state().getAckRid().rid));
        } catch (Throwable t) {
            captureFailure(t);
            throw wrap(t);
        }
    }

    @When("the supervisor approves the packet with supervisor login data")
    public void theSupervisorApprovesThePacketWithSupervisorLoginData() {
        try {
            assertNotNull(state().getSupervisorUserId(), "supervisor login data was not set in the feature");
            String rid = state().getPreviewRid().getRid().trim();
            cacheSupervisorRolesIfNeeded();
            EodApprovalPage eod = state().getHomePage().clickeodApprovalImageView(state().stage(), state().scene());
            state().setEodApprovalPage(eod);
            eod.clickOnfilterField();
            eod.enterFilterDetails(rid);
            eod.clickOnApprovalBtn();
            AuthenticationPage auth = eod.clickOnAuthenticateBtn();
            auth.enterUserName(state().getSupervisorUserId());
            auth.enterPassword(state().getSupervisorPassword());
            auth.completeSupervisorPasswordAuth();
            state().getRobotActions().clickWindow();
            state().getHomePage().clickHomeImg();
            assertEquals(state().getPreviewRid().getRid(), state().getAckRid().getRid());
            info("EOD approved by supervisor userId=" + state().getSupervisorUserId() + " for RID=" + rid);
        } catch (Throwable t) {
            captureFailure(t);
            throw wrap(t);
        }
    }

    /**
     * Registration Client writes user roles only after a login-page authentication.
     * EOD supervisor auth reads those local roles, so 9732 must log in once before approval.
     */
    private void cacheSupervisorRolesIfNeeded() {
        if (RegistrationContext.supervisorRolesCached()) {
            return;
        }
        String supervisorId = state().getSupervisorUserId();
        String supervisorPwd = state().getSupervisorPassword();
        String operatorId = state().getOperatorUserId();
        String operatorPwd = state().getOperatorPassword();
        logger.info("Caching supervisor roles by logging in as {}", supervisorId);
        state().getLoginPage().logoutToLoginScreen();
        state().getLoginPage().loginWithPassword(supervisorId, supervisorPwd);
        state().getLoginPage().logoutToLoginScreen();
        HomePage home = state().getLoginPage().loginWithPassword(operatorId, operatorPwd);
        state().setHomePage(home);
        home.clickHomeImg();
        RegistrationContext.setSupervisorRolesCached(true);
        info("Supervisor roles cached for userId=" + supervisorId);
    }

    @When("the operator uploads the packet")
    public void theOperatorUploadsThePacket() throws Exception {
        try {
            if (!"Y".equalsIgnoreCase(PropertiesUtil.getKeyValue("upload"))) {
                state().setUploadResult(true);
                info("Upload skipped because upload=N in config");
                return;
            }
            String rid = state().getPreviewRid().getRid().trim();
            UploadPacketPage upload = state().getHomePage().clickuploadPacketImageView(state().stage(), state().scene());
            state().setUploadPacketPage(upload);
            upload.selectPacket(rid);
            state().getButtons().clickuploadBtn();
            boolean ok = upload.verifyPacketUpload(rid);
            state().setUploadResult(ok);
            assertTrue(ok, "Packet upload verification failed for RID=" + rid);
            info("Packet uploaded for RID=" + rid);
        } catch (Throwable t) {
            captureFailure(t);
            throw wrap(t);
        }
    }

    @When("the operator logs out")
    public void theOperatorLogsOut() {
        try {
            state().getHomePage().clickHomeImg();
            state().getButtons().clickConfirmBtn();
        } catch (Exception | AssertionError e) {
            logger.warn("Home confirm during logout: {}", e.toString());
        }
        try {
            state().getLoginPage().logout();
            state().getButtons().clickConfirmBtn();
            info("Operator logged out");
        } catch (Exception | AssertionError e) {
            logger.warn("Logout: {}", e.toString());
        }
    }

    @When("the operator completes onboard using the feature login and biometric data")
    public void theOperatorCompletesOnboardUsingTheFeatureLoginAndBiometricData() {
        try {
            new registrationtest.testcases.NewReg().operatorOnboard(
                    state().robot(),
                    state().getOperatorUserId(),
                    state().getOperatorPassword(),
                    state().identityJson(),
                    state().getCaseLabel(),
                    state().stage());
            // Onboard does not produce RID; mark a synthetic success for the Then step
            registrationtest.pojo.output.RID rid = new registrationtest.pojo.output.RID();
            rid.rid = "ONBOARD-OK";
            rid.setResult(true);
            state().setPreviewRid(rid);
            state().setUploadResult(true);
            info("Operator onboard completed for userId=" + state().getOperatorUserId());
        } catch (Throwable t) {
            captureFailure(t);
            throw wrap(t);
        }
    }

    @When("the reviewer completes onboard using the feature login and biometric data")
    public void theReviewerCompletesOnboardUsingTheFeatureLoginAndBiometricData() {
        try {
            new registrationtest.testcases.NewReg().operatorOnboard(
                    state().robot(),
                    state().getReviewerUserId(),
                    state().getReviewerPassword(),
                    state().identityJson(),
                    state().getCaseLabel(),
                    state().stage());
            registrationtest.pojo.output.RID rid = new registrationtest.pojo.output.RID();
            rid.rid = "ONBOARD-OK";
            rid.setResult(true);
            state().setPreviewRid(rid);
            state().setUploadResult(true);
            info("Reviewer onboard completed for userId=" + state().getReviewerUserId());
        } catch (Throwable t) {
            captureFailure(t);
            throw wrap(t);
        }
    }

    @When("the biometric correction request is prepared from the feature data")
    public void theBiometricCorrectionRequestIsPreparedFromTheFeatureData() {
        try {
            String prepared = registrationtest.testcases.BioCorrectionSeed.prepare(
                    state().robot(),
                    state().getOperatorUserId(),
                    state().getOperatorPassword(),
                    state().getSupervisorUserId(),
                    state().getSupervisorPassword(),
                    state().stage(),
                    state().identityJson(),
                    state().getCaseLabel(),
                    RegistrationContext.applicationContext());
            org.json.JSONObject root = new org.json.JSONObject(prepared);
            state().setIdentity(root.getJSONObject("identity"));
            info("Biometric correction request prepared");
        } catch (Throwable t) {
            captureFailure(t);
            throw wrap(t);
        }
    }

    @When("the operator starts biometric correction")
    public void theOperatorStartsBiometricCorrection() {
        state().getHomePage().clickbioCorrectionImage();
        state().setDemographicPage(new registrationtest.pages.DemographicPage(state().robot()));
        info("Started biometric correction");
    }

    @Then("the registration RID should be generated")
    public void theRegistrationRidShouldBeGenerated() {
        if (state().getError() != null) {
            fail("Earlier step failed: " + state().getError().getMessage(), state().getError());
        }
        assertNotNull(state().getPreviewRid(), "Preview RID object is null");
        assertNotNull(state().getPreviewRid().rid, "RID is null");
        assertFalse(state().getPreviewRid().rid.trim().isEmpty(), "RID is empty");
        try {
            if (!"ONBOARD-OK".equals(state().getPreviewRid().rid)) {
                state().getPreviewRid().appidrid = state().getPreviewRid().getAppidrid(
                        RegistrationContext.applicationContext(), state().getPreviewRid().rid);
            }
            state().getPreviewRid().setResult(state().isUploadResult());
        } catch (Exception e) {
            logger.warn("Could not enrich RID appid mapping", e);
        }
        info("SUCCESS RID=" + state().getPreviewRid().rid);
        if (ExtentReportUtil.test1 != null) {
            ExtentReportUtil.test1.log(Status.PASS, "TESTCASE PASS RID=" + state().getPreviewRid().rid);
        }
    }

    private static Map<String, String> asMap(DataTable table) {
        Map<String, String> map = new LinkedHashMap<>();
        for (List<String> row : table.asLists()) {
            if (row == null || row.isEmpty()) {
                continue;
            }
            String key = row.get(0) == null ? "" : row.get(0).trim();
            if (key.isEmpty() || key.equalsIgnoreCase("field") || key.equalsIgnoreCase("key")) {
                continue;
            }
            String value = row.size() > 1 && row.get(1) != null ? row.get(1).trim() : "";
            map.put(key, value);
        }
        // Also support Maps form: | userId | 9731 |
        if (map.isEmpty()) {
            map.putAll(table.asMap(String.class, String.class));
        }
        return map;
    }

    private static String requireConfig(String key) throws Exception {
        String value = PropertiesUtil.getKeyValue(key);
        assertNotNull(value, "Missing config key: " + key);
        assertFalse(value.isBlank(), "Blank config key: " + key);
        return value.trim();
    }

    private static String required(Map<String, String> data, String key) {
        String value = data.get(key);
        if (value == null || value.isBlank()) {
            // try case-insensitive
            for (Map.Entry<String, String> e : data.entrySet()) {
                if (e.getKey() != null && e.getKey().trim().equalsIgnoreCase(key)) {
                    value = e.getValue();
                    break;
                }
            }
        }
        assertNotNull(value, "Missing required data table key: " + key);
        assertFalse(value.isBlank(), "Blank required data table key: " + key);
        return value.trim();
    }

    private static String first(Map<String, String> row, String... keys) {
        for (String key : keys) {
            if (row.containsKey(key) && row.get(key) != null && !row.get(key).isBlank()) {
                return row.get(key);
            }
            for (Map.Entry<String, String> e : row.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase(key) && e.getValue() != null
                        && !e.getValue().isBlank()) {
                    return e.getValue();
                }
            }
        }
        return null;
    }

    private void info(String message) {
        logger.info(message);
        if (ExtentReportUtil.test1 != null) {
            ExtentReportUtil.test1.info(message);
        }
    }

    private void captureFailure(Throwable t) {
        state().setError(t);
        logger.error("Step failed", t);
        try {
            if (ExtentReportUtil.test1 != null) {
                ExtentReportUtil.test1.log(Status.FAIL, t);
                ExtentReportUtil.test1.addScreenCaptureFromPath(WaitsUtil.capture());
            }
        } catch (Exception ignored) {
            // best effort
        }
    }

    private static RuntimeException wrap(Throwable t) {
        if (t instanceof RuntimeException re) {
            return re;
        }
        if (t instanceof Error err) {
            throw err;
        }
        return new RuntimeException(t);
    }
}
