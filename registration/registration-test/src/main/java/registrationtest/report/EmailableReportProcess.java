package registrationtest.report;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Starts {@link EmailableReportLauncher} with setuplib on the classpath so
 * apitest-commons stays off the JavaFX RegistrationMain classpath.
 */
public final class EmailableReportProcess {

    private static final org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(EmailableReportProcess.class);

    private EmailableReportProcess() {
    }

    public static void generate() {
        try {
            File setupLib = firstExisting(new File("setuplib"), new File("target/setuplib"));
            if (setupLib == null) {
                logger.error("setuplib is missing. Package registration-test so EmailableReport can run.");
                return;
            }
            String classpath = classpathEntry() + File.pathSeparator + new File(setupLib, "*").getPath();
            String javaBin = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            List<String> command = new ArrayList<>();
            command.add(javaBin);
            String hostname = registrationtest.utility.PropertiesUtil.getKeyValue("mosip.hostname");
            if (hostname != null && !hostname.isBlank()) {
                command.add("-Dmosip.hostname=" + hostname.trim());
                command.add("-Denv.endpoint=https://" + hostname.trim());
            }
            String keycloak = registrationtest.utility.PropertiesUtil.getKeyValue("setup.keycloak.url");
            if (keycloak != null && !keycloak.isBlank()) {
                command.add("-Denv.keycloak=" + keycloak.trim());
            }
            command.add("-cp");
            command.add(classpath);
            command.add(EmailableReportLauncher.class.getName());
            Process process = new ProcessBuilder(command)
                    .directory(new File(System.getProperty("user.dir")))
                    .inheritIO()
                    .start();
            if (!process.waitFor(10, TimeUnit.MINUTES)) {
                process.destroyForcibly();
                logger.error("EmailableReport timed out");
                return;
            }
            if (process.exitValue() != 0) {
                logger.error("EmailableReport exited with {}", process.exitValue());
            } else {
                logger.info("Emailable report written under report/");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.error("EmailableReport interrupted", e);
        } catch (Exception e) {
            logger.error("EmailableReport could not be started", e);
        }
    }

    private static String classpathEntry() {
        File packaged = new File("registration-test.jar");
        if (packaged.isFile()) {
            return packaged.getPath();
        }
        File[] jars = new File("target").listFiles((dir, name) -> name.startsWith("registration-test")
                && name.endsWith(".jar") && !name.contains("sources") && !name.contains("javadoc"));
        if (jars != null && jars.length > 0) {
            return jars[0].getPath();
        }
        return new File("target/classes").getPath();
    }

    private static File firstExisting(File... candidates) {
        for (File candidate : candidates) {
            if (candidate.isDirectory()) {
                return candidate;
            }
        }
        return null;
    }
}
