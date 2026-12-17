package registrationtest.cucumber;

import org.springframework.context.ApplicationContext;
import org.testfx.api.FxRobot;

import javafx.stage.Stage;
import registrationtest.pojo.output.RID;

/**
 * Shared JavaFX / TestFX state for Cucumber steps. Populated by
 * {@link registrationtest.runapplication.RegistrationMain} after the client stage is ready.
 */
public final class RegistrationContext {

    private static FxRobot robot;
    private static Stage primaryStage;
    private static ApplicationContext applicationContext;
    private static String operatorId;
    private static String operatorPwd;
    private static String supervisorId;
    private static String supervisorPwd;
    private static String reviewerUserid;
    private static String reviewerpwd;

    private static String lastCaseName;
    private static RID lastRid;
    private static Boolean lastOnboardFlag;
    private static Throwable lastError;
    /** Local Derby only stores roles after a successful login-page authentication. */
    private static boolean supervisorRolesCached;

    private RegistrationContext() {
    }

    public static void init(FxRobot robot, Stage primaryStage, ApplicationContext applicationContext,
            String operatorId, String operatorPwd, String supervisorId, String supervisorPwd,
            String reviewerUserid, String reviewerpwd) {
        RegistrationContext.robot = robot;
        RegistrationContext.primaryStage = primaryStage;
        RegistrationContext.applicationContext = applicationContext;
        RegistrationContext.operatorId = operatorId;
        RegistrationContext.operatorPwd = operatorPwd;
        RegistrationContext.supervisorId = supervisorId;
        RegistrationContext.supervisorPwd = supervisorPwd;
        RegistrationContext.reviewerUserid = reviewerUserid;
        RegistrationContext.reviewerpwd = reviewerpwd;
    }

    public static void clearScenarioResult() {
        lastCaseName = null;
        lastRid = null;
        lastOnboardFlag = null;
        lastError = null;
    }

    public static FxRobot robot() {
        requireReady();
        return robot;
    }

    public static Stage primaryStage() {
        requireReady();
        return primaryStage;
    }

    public static ApplicationContext applicationContext() {
        requireReady();
        return applicationContext;
    }

    public static String operatorId() {
        return operatorId;
    }

    public static String operatorPwd() {
        return operatorPwd;
    }

    public static String supervisorId() {
        return supervisorId;
    }

    public static String supervisorPwd() {
        return supervisorPwd;
    }

    public static String reviewerUserid() {
        return reviewerUserid;
    }

    public static String reviewerpwd() {
        return reviewerpwd;
    }

    public static void setLastCaseName(String lastCaseName) {
        RegistrationContext.lastCaseName = lastCaseName;
    }

    public static String lastCaseName() {
        return lastCaseName;
    }

    public static void setLastRid(RID lastRid) {
        RegistrationContext.lastRid = lastRid;
    }

    public static RID lastRid() {
        return lastRid;
    }

    public static void setLastOnboardFlag(Boolean lastOnboardFlag) {
        RegistrationContext.lastOnboardFlag = lastOnboardFlag;
    }

    public static Boolean lastOnboardFlag() {
        return lastOnboardFlag;
    }

    public static void setLastError(Throwable lastError) {
        RegistrationContext.lastError = lastError;
    }

    public static Throwable lastError() {
        return lastError;
    }

    public static boolean isReady() {
        return robot != null && primaryStage != null;
    }

    public static boolean supervisorRolesCached() {
        return supervisorRolesCached;
    }

    public static void setSupervisorRolesCached(boolean supervisorRolesCached) {
        RegistrationContext.supervisorRolesCached = supervisorRolesCached;
    }

    private static void requireReady() {
        if (!isReady()) {
            throw new IllegalStateException(
                    "Registration client is not ready. RegistrationMain must start the client before Cucumber scenarios run.");
        }
    }
}
