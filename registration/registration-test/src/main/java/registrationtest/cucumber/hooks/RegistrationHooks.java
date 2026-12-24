package registrationtest.cucumber.hooks;

import com.aventstack.extentreports.Status;

import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.Scenario;
import registrationtest.cucumber.RegistrationContext;
import registrationtest.cucumber.ScenarioFlowState;
import registrationtest.utility.ExtentReportUtil;
import registrationtest.utility.WaitsUtil;

public class RegistrationHooks {

    private static final org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(RegistrationHooks.class);
    private final WaitsUtil waitsUtil = new WaitsUtil();

    @Before
    public void beforeScenario(Scenario scenario) {
        RegistrationContext.clearScenarioResult();
        ScenarioFlowState.reset();
        logger.info("Starting scenario: {}", scenario.getName());
        try {
            if (ExtentReportUtil.reports != null) {
                ExtentReportUtil.test1 = ExtentReportUtil.reports.createTest(scenario.getName());
            }
        } catch (Exception e) {
            logger.warn("Could not create Extent test for scenario {}", scenario.getName(), e);
        }
    }

    @After
    public void afterScenario(Scenario scenario) {
        try {
            if (scenario.isFailed()) {
                waitsUtil.capture();
                recoverClientAfterFailure();
                if (ExtentReportUtil.test1 != null) {
                    ExtentReportUtil.test1.log(Status.FAIL, "Scenario failed: " + scenario.getName());
                    if (RegistrationContext.lastError() != null) {
                        ExtentReportUtil.test1.log(Status.FAIL, RegistrationContext.lastError());
                    }
                }
            } else if (ExtentReportUtil.test1 != null) {
                ExtentReportUtil.test1.log(Status.PASS, "Scenario passed: " + scenario.getName());
            }
            if (ExtentReportUtil.reports != null) {
                ExtentReportUtil.reports.flush();
            }
        } catch (Exception e) {
            logger.error("After-scenario cleanup failed for {}", scenario.getName(), e);
        }
    }

    private void recoverClientAfterFailure() {
        try {
            if (!RegistrationContext.isReady()) {
                return;
            }
            javafx.stage.Stage stage = RegistrationContext.primaryStage();
            registrationtest.pages.HomePage home = new registrationtest.pages.HomePage(
                    RegistrationContext.robot(), stage, stage.getScene());
            try {
                new registrationtest.utility.RobotActions(RegistrationContext.robot()).closeWindow();
            } catch (Exception ignored) {
                // no popup to close
            }
            try {
                home.clickHomeImg();
                new registrationtest.controls.Buttons(RegistrationContext.robot()).clickConfirmBtn();
            } catch (Exception ignored) {
                // already on login or home
            }
            try {
                registrationtest.pages.LoginPage loginPage = new registrationtest.pages.LoginPage(
                        RegistrationContext.robot());
                loginPage.logoutToLoginScreen();
            } catch (Exception ignored) {
                // next scenario reloads the login screen
            }
        } catch (Exception e) {
            logger.warn("Could not recover registration client after failed scenario", e);
        }
    }
}
