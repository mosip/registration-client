package registrationtest.report;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One place for the sentence shown as "Step description" in the emailable report.
 * Callers pass the automation log detail and reuse {@link #describe(String)}.
 */
public final class StepDescriptions {

    private static final Pattern MESSAGE = Pattern.compile("(?:\\d{2}:\\d{2}:\\d{2}\\s+)?(?:INFO|ERROR)\\s+\\S+:\\s*(.*)");
    private static final Pattern USER_ID = Pattern.compile("(?i)set(?:Invalid)?UserId:?\\s*(\\d+)");
    private static final Pattern FIELD_ID = Pattern.compile("id==([A-Za-z0-9_]+)");
    private static final Pattern MODALITY = Pattern.compile("clickModality\\s*=\\s*#?([A-Za-z0-9_]+)");

    private StepDescriptions() {
    }

    public static String describe(String detail) {
        String message = messageOf(detail);
        if (message.isEmpty()) {
            return "Automation step.";
        }
        String lower = message.toLowerCase(Locale.ROOT);
        if (lower.contains("password authentication failed")) {
            return "The database rejected the postgres password, so this scenario failed.";
        }
        if (lower.startsWith("result:")) {
            return "Scenario finished. " + message.substring(message.indexOf(':') + 1).trim();
        }
        if (lower.contains("created preregistrationid")) {
            return "Created a Pre-Registration application through the API to use on the demographic page.";
        }
        if (lower.contains("pre-registration data fetched")) {
            return "Entered the Pre-Registration ID on the demographic page and fetched the applicant data.";
        }
        if (lower.contains("fetchpreregistrationdata")) {
            return "Started fetching the Pre-Registration application on the demographic page.";
        }
        if (lower.contains("pre-registration creation failed")) {
            return "Creating the Pre-Registration application through the API failed.";
        }
        if (lower.contains("uploading poe document")) {
            return "Uploaded a proof of exception document.";
        }
        if (lower.contains("deleting poe document")) {
            return "Deleted the uploaded proof of exception document.";
        }
        if (lower.contains("biometrics retained")) {
            return "Went back to the biometric screen and confirmed the captured biometrics were kept.";
        }
        if (lower.contains("sync completed")) {
            return "Master data sync finished and the success alert was dismissed.";
        }
        if (lower.contains("operator onboarding")) {
            return "Operator onboarding completed for this login.";
        }
        if (lower.contains("new filename") || lower.contains("lost filename") || lower.contains("update filename")) {
            return "Opened the scenario file and started the registration flow.";
        }
        if (lower.contains("exception") && lower.contains("not found")) {
            return "A required screen control was not found or was not enabled in time.";
        }
        Matcher user = USER_ID.matcher(message);
        if (user.find()) {
            if (lower.contains("invalid")) {
                return "Entered an invalid operator id " + user.group(1) + " to check the login validation.";
            }
            return "Entered operator id " + user.group(1) + " in the user id field.";
        }
        if (lower.contains("setpassword")) {
            return "Entered the operator password.";
        }
        if (lower.contains("submitwithoutuserid")) {
            return "Submitted the login form with the user id left empty.";
        }
        if (lower.contains("clickcancelbtn")) {
            return "Clicked Cancel.";
        }
        if (lower.contains("clickconfirmbtn")) {
            return "Clicked Confirm.";
        }
        if (lower.contains("clicksubmitbtn")) {
            return "Clicked Submit.";
        }
        if (lower.contains("clicknextbtn")) {
            return "Clicked Next to move to the following screen.";
        }
        if (lower.contains("clickcontinuebtn")) {
            return "Clicked Continue.";
        }
        if (lower.contains("clickauthenticatebtn") || lower.contains("clickonauthenticatebtn")) {
            return "Clicked Authenticate.";
        }
        if (lower.contains("clickonfilterfield")) {
            return "Opened the filter field on the approval screen.";
        }
        if (lower.contains("enterfilterdetails")) {
            return "Entered the filter value used to find the registration.";
        }
        if (lower.contains("clickonapprovalbtn")) {
            return "Clicked the approval action for the filtered registration.";
        }
        if (lower.contains("clickuploadbtn")) {
            return "Clicked Upload to send the registration packet.";
        }
        if (lower.contains("exception_photo") || lower.contains("exceptions")) {
            return "Captured the exception photo for a biometric that could not be scanned.";
        }
        Matcher modality = MODALITY.matcher(message);
        if (modality.find()) {
            return modalityDescription(modality.group(1));
        }
        Matcher field = FIELD_ID.matcher(message);
        if (field.find()) {
            return "Filled " + label(field.group(1)) + " on the demographic screen.";
        }
        if (lower.contains("screenshot")) {
            return "Captured a screenshot of the current screen.";
        }
        if (lower.startsWith("rid")) {
            return "Registration id was created for this scenario.";
        }
        return "Performed " + label(message.split("\\s+")[0]) + ".";
    }

    private static String modalityDescription(String token) {
        String value = token.toUpperCase(Locale.ROOT);
        if (value.contains("SCANBTN")) {
            return "Clicked Scan to capture the selected biometric.";
        }
        if (value.contains("IRIS")) {
            return "Selected the iris capture.";
        }
        if (value.contains("THUMB")) {
            return "Selected the thumbs fingerprint slab.";
        }
        if (value.contains("FINGERPRINT_SLAB_LEFT")) {
            return "Selected the left-hand fingerprint slab.";
        }
        if (value.contains("FINGERPRINT_SLAB_RIGHT")) {
            return "Selected the right-hand fingerprint slab.";
        }
        if (value.contains("FACE")) {
            return "Selected the face capture.";
        }
        return "Selected biometric modality " + label(token) + ".";
    }

    private static String messageOf(String detail) {
        if (detail == null) {
            return "";
        }
        Matcher matcher = MESSAGE.matcher(detail.trim());
        return (matcher.find() ? matcher.group(1) : detail.trim()).trim();
    }

    private static String label(String token) {
        String words = token.replaceAll("(?<=[a-z])(?=[A-Z])", " ")
                .replace('_', ' ')
                .replaceAll("\\s+", " ")
                .trim()
                .toLowerCase(Locale.ROOT);
        return words.isEmpty() ? token : words;
    }
}
