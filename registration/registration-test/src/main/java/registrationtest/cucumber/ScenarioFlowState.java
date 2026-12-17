package registrationtest.cucumber;

import java.util.LinkedHashMap;
import java.util.Map;

import org.json.JSONObject;
import org.testfx.api.FxRobot;

import javafx.scene.Scene;
import javafx.stage.Stage;
import registrationtest.controls.Buttons;
import registrationtest.pages.AuthenticationPage;
import registrationtest.pages.DemographicPage;
import registrationtest.pages.EodApprovalPage;
import registrationtest.pages.HomePage;
import registrationtest.pages.LoginPage;
import registrationtest.pages.SelectLanguagePage;
import registrationtest.pages.UploadPacketPage;
import registrationtest.pages.WebViewDocument;
import registrationtest.pojo.output.RID;
import registrationtest.utility.RobotActions;

/**
 * Per-scenario UI + identity state built from feature steps/data tables.
 */
public final class ScenarioFlowState {

    private static final ThreadLocal<ScenarioFlowState> CURRENT = ThreadLocal.withInitial(ScenarioFlowState::new);

    private String operatorUserId;
    private String operatorPassword;
    private String supervisorUserId;
    private String supervisorPassword;
    private String reviewerUserId;
    private String reviewerPassword;
    private String process = "New";
    private String ageGroup = "ADULT";
    private String preferredLang = "English";
    private String caseLabel = "feature";
    private JSONObject identity = new JSONObject();
    private final Map<String, String> demographicOverrides = new LinkedHashMap<>();
    private LoginPage loginPage;
    private HomePage homePage;
    private DemographicPage demographicPage;
    private WebViewDocument webViewDocument;
    private AuthenticationPage authenticationPage;
    private EodApprovalPage eodApprovalPage;
    private UploadPacketPage uploadPacketPage;
    private SelectLanguagePage selectLanguagePage;
    private Buttons buttons;
    private RobotActions robotActions;
    private RID previewRid;
    private RID ackRid;
    private boolean uploadResult;
    private Throwable error;

    public static ScenarioFlowState get() {
        return CURRENT.get();
    }

    public static void reset() {
        CURRENT.remove();
    }

    public FxRobot robot() {
        return RegistrationContext.robot();
    }

    public Stage stage() {
        return RegistrationContext.primaryStage();
    }

    public Scene scene() {
        return stage() == null ? null : stage().getScene();
    }

    public void ensureUiHelpers() {
        if (loginPage == null) {
            loginPage = new LoginPage(robot());
            buttons = new Buttons(robot());
            authenticationPage = new AuthenticationPage(robot());
            robotActions = new RobotActions(robot());
            selectLanguagePage = new SelectLanguagePage(robot());
        }
    }

    public String getOperatorUserId() {
        return operatorUserId;
    }

    public void setOperatorUserId(String operatorUserId) {
        this.operatorUserId = operatorUserId;
    }

    public String getOperatorPassword() {
        return operatorPassword;
    }

    public void setOperatorPassword(String operatorPassword) {
        this.operatorPassword = operatorPassword;
    }

    public String getSupervisorUserId() {
        return supervisorUserId;
    }

    public void setSupervisorUserId(String supervisorUserId) {
        this.supervisorUserId = supervisorUserId;
    }

    public String getSupervisorPassword() {
        return supervisorPassword;
    }

    public void setSupervisorPassword(String supervisorPassword) {
        this.supervisorPassword = supervisorPassword;
    }

    public String getReviewerUserId() {
        return reviewerUserId;
    }

    public void setReviewerUserId(String reviewerUserId) {
        this.reviewerUserId = reviewerUserId;
    }

    public String getReviewerPassword() {
        return reviewerPassword;
    }

    public void setReviewerPassword(String reviewerPassword) {
        this.reviewerPassword = reviewerPassword;
    }

    public String getProcess() {
        return process;
    }

    public void setProcess(String process) {
        this.process = process;
    }

    public String getAgeGroup() {
        return ageGroup;
    }

    public void setAgeGroup(String ageGroup) {
        this.ageGroup = ageGroup;
    }

    public String getPreferredLang() {
        return preferredLang;
    }

    public void setPreferredLang(String preferredLang) {
        this.preferredLang = preferredLang;
    }

    public String getCaseLabel() {
        return caseLabel;
    }

    public void setCaseLabel(String caseLabel) {
        this.caseLabel = caseLabel;
    }

    public JSONObject getIdentity() {
        return identity;
    }

    public void setIdentity(JSONObject identity) {
        this.identity = identity == null ? new JSONObject() : identity;
    }

    public Map<String, String> getDemographicOverrides() {
        return demographicOverrides;
    }

    public LoginPage getLoginPage() {
        return loginPage;
    }

    public void setLoginPage(LoginPage loginPage) {
        this.loginPage = loginPage;
    }

    public HomePage getHomePage() {
        return homePage;
    }

    public void setHomePage(HomePage homePage) {
        this.homePage = homePage;
    }

    public DemographicPage getDemographicPage() {
        return demographicPage;
    }

    public void setDemographicPage(DemographicPage demographicPage) {
        this.demographicPage = demographicPage;
    }

    public WebViewDocument getWebViewDocument() {
        return webViewDocument;
    }

    public void setWebViewDocument(WebViewDocument webViewDocument) {
        this.webViewDocument = webViewDocument;
    }

    public AuthenticationPage getAuthenticationPage() {
        return authenticationPage;
    }

    public EodApprovalPage getEodApprovalPage() {
        return eodApprovalPage;
    }

    public void setEodApprovalPage(EodApprovalPage eodApprovalPage) {
        this.eodApprovalPage = eodApprovalPage;
    }

    public UploadPacketPage getUploadPacketPage() {
        return uploadPacketPage;
    }

    public void setUploadPacketPage(UploadPacketPage uploadPacketPage) {
        this.uploadPacketPage = uploadPacketPage;
    }

    public SelectLanguagePage getSelectLanguagePage() {
        return selectLanguagePage;
    }

    public Buttons getButtons() {
        return buttons;
    }

    public RobotActions getRobotActions() {
        return robotActions;
    }

    public RID getPreviewRid() {
        return previewRid;
    }

    public void setPreviewRid(RID previewRid) {
        this.previewRid = previewRid;
    }

    public RID getAckRid() {
        return ackRid;
    }

    public void setAckRid(RID ackRid) {
        this.ackRid = ackRid;
    }

    public boolean isUploadResult() {
        return uploadResult;
    }

    public void setUploadResult(boolean uploadResult) {
        this.uploadResult = uploadResult;
    }

    public Throwable getError() {
        return error;
    }

    public void setError(Throwable error) {
        this.error = error;
    }

    public String identityJson() {
        JSONObject root = new JSONObject();
        root.put("identity", identity);
        return root.toString();
    }
}
