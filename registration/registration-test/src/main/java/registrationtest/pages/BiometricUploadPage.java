package registrationtest.pages;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Optional;

import org.testfx.api.FxRobot;
import org.testfx.util.WaitForAsyncUtils;

import javafx.application.Platform;
import javafx.geometry.VerticalDirection;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import registrationtest.controls.Buttons;
import registrationtest.utility.ExtentReportUtil;
import registrationtest.utility.JsonUtil;
import registrationtest.utility.PropertiesUtil;
import registrationtest.utility.WaitsUtil;

public class BiometricUploadPage {

	private static final org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(BiometricUploadPage.class);
	FxRobot robot;
	WaitsUtil waitsUtil;
	String BiometricDetail = "#BiometricDetail";
	String scanBtn = "canBtn";
	String IRIS_DOUBLE = "IRIS_DOUBLE";
	String FINGERPRINT_SLAB_RIGHT = "FINGERPRINT_SLAB_RIGHT";
	String FINGERPRINT_SLAB_LEFT = "FINGERPRINT_SLAB_LEFT";
	String FINGERPRINT_SLAB_THUMBS = "FINGERPRINT_SLAB_THUMBS";
	String FACE = "FACE";
	String EXCEPTION_PHOTO = "EXCEPTION_PHOTO";
	String alertImage = "#alertImage";
	String exit = "#exit";
	String success = "#context";
	Buttons buttons;

	String thresholdScoreLabel = "hresholdScoreLabel";
	String qualityScore = "ualityScore";
	String attemptSlap = "ttemptSlap";
	BioCorrectionPage bioCorrectionPage;

	public BiometricUploadPage(FxRobot robot) {
		logger.info("BiometricUploadPage Constructor");

		this.robot = robot;
		waitsUtil = new WaitsUtil(robot);
		buttons = new Buttons(robot);
		bioCorrectionPage = new BioCorrectionPage(robot);
		// waitsUtil.clickNodeAssert( BiometricDetail);

	}

	public int getThresholdScoreLabel(String idBioType) {
		idBioType = idBioType.equals("#") ? idBioType.concat("t") : idBioType.concat("T");
		Label thresholdScore = lookupScoreLabel(idBioType + thresholdScoreLabel);
		if (thresholdScore == null) {
			thresholdScore = waitsUtil.waitForNode(idBioType + thresholdScoreLabel, Label.class);
		}
		String val = thresholdScore.getText();
		val = val.replace("%", "");
		if (val.equalsIgnoreCase(""))
			val = "0";
		return Integer.parseInt(val);

	}

	public void setThresholdScoreLabel(String thresholdScoreLabel) {
		this.thresholdScoreLabel = thresholdScoreLabel;
	}

	public int getQualityScore(String idBioType) {

		idBioType = idBioType.equals("#") ? idBioType.concat("q") : idBioType.concat("Q");

		Label score = lookupScoreLabel(idBioType + qualityScore);
		if (score == null) {
			score = waitsUtil.waitForNode(idBioType + qualityScore, Label.class);
		}
		String val = score.getText();
		val = val.replace("%", "");
		if (val.equalsIgnoreCase(""))
			val = "0";
		return Integer.parseInt(val);
	}

	public void setQualityScore(String qualityScore) {
		this.qualityScore = qualityScore;
	}

	public int getAttemptSlap(String idBioType) {

		idBioType = idBioType.equals("#") ? idBioType.concat("a") : idBioType.concat("A");

		Label slap = lookupScoreLabel(idBioType + attemptSlap);
		if (slap == null) {
			return 0;
		}
		String val = slap.getText();
		val = val.replace("%", "");
		if (val.equalsIgnoreCase(""))
			val = "0";
		return Integer.parseInt(val);
	}

	public void setAttemptSlap(String attemptSlap) {
		this.attemptSlap = attemptSlap;
	}

	public void exceptionsIrisDouble(String idBioType, String idModality, String jsonContent, String subType) {

		logger.info("  Bio attributes upload with List");

		List<String> listException = null;
		Boolean flag = false;
		try {
			listException = exceptionList(jsonContent);
			// IRIS DOUBLE
			clickModality(idBioType, idModality);

			WaitForAsyncUtils.waitForFxEvents();
			if (listException.contains("leftEye") && listException.contains("rightEye")) {
				clickExceptionAttribute("leftEye");
				clickExceptionAttribute("rightEye");
				flag = true;
			} else if (listException.contains("leftEye")) {
				clickExceptionAttribute("leftEye");
			} else if (listException.contains("rightEye")) {
				clickExceptionAttribute("rightEye");
			}
			if (flag == false)
				clickScanBtn(idBioType, jsonContent, idModality);
		} catch (Exception e) {
			logger.error("", e);
		}
	}

	public void exceptionsFingerPrintSlabThumbs(String idBioType, String idModality, String jsonContent,
			String subType) {

		logger.info("  Bio attributes upload with List");

		List<String> listException = null;
		Boolean flag = false;
		try {
			listException = exceptionList(jsonContent);
			// FINGERPRINT_SLAB_THUMBS
			clickModality(idBioType, idModality);

			WaitForAsyncUtils.waitForFxEvents();
			if (listException.contains("leftThumb") && listException.contains("rightThumb")) {
				clickExceptionAttribute("leftThumb");
				clickExceptionAttribute("rightThumb");
				flag = true;
			} else if (listException.contains("leftThumb")) {
				clickExceptionAttribute("leftThumb");
			} else if (listException.contains("rightThumb")) {
				clickExceptionAttribute("rightThumb");
			}
			if (flag == false)
				clickScanBtn(idBioType, jsonContent, idModality);
		} catch (Exception e) {
			logger.error("", e);
		}
	}

	public void exceptionsFingerPrintSlabRight(String idBioType, String idModality, String jsonContent,
			String subType) {

		logger.info("  Bio attributes upload with List");

		List<String> listException = null;
		Boolean flag = false;
		try {
			listException = exceptionList(jsonContent);
			// FINGERPRINT_SLAB_RIGHT
			clickModality(idBioType, idModality);
			WaitForAsyncUtils.waitForFxEvents();

			if (listException.contains("rightIndex") && listException.contains("rightLittle")
					&& listException.contains("rightRing") && listException.contains("rightMiddle")) {
				clickExceptionAttribute("rightIndex");
				clickExceptionAttribute("rightLittle");
				clickExceptionAttribute("rightRing");
				clickExceptionAttribute("rightMiddle");
				flag = true;
			} else {
				if (listException.contains("rightIndex")) {
					clickExceptionAttribute("rightIndex");
				}
				if (listException.contains("rightLittle")) {
					clickExceptionAttribute("rightLittle");
				}
				if (listException.contains("rightRing")) {
					clickExceptionAttribute("rightRing");
				}
				if (listException.contains("rightMiddle")) {
					clickExceptionAttribute("rightMiddle");
				}
			}
			WaitForAsyncUtils.waitForFxEvents();
			if (flag == false)
				clickScanBtn(idBioType, jsonContent, idModality);
		}  catch (Exception e) {
			logger.error("", e);
		}
	}

	public List<String> bioAuthAttributeList(String identity) {
		List<String> bioAuthAttList = new LinkedList<String>();
		String bioAuthAttributes = null;
		try {
			bioAuthAttributes = PropertiesUtil.getKeyValue("bioAuthAttributes");

			bioAuthAttList = JsonUtil.JsonObjArrayListParsing(identity, bioAuthAttributes);
		} catch (Exception e) {
			logger.error("", e);
		}

		return bioAuthAttList;
	}

	public List<String> bioAttributeList(String identity) {
		List<String> bioAttList = new LinkedList<String>();
		String bioAttributes = null;
		try {
			bioAttributes = PropertiesUtil.getKeyValue("bioAttributes");
			bioAttList = JsonUtil.JsonObjArrayListParsing(identity, bioAttributes);
		} catch (Exception e) {
			logger.error("", e);
		}

		return bioAttList;
	}

	public List<String> infantBioAttributeList(String identity) {
		List<String> bioAttList = new LinkedList<String>();
		String bioAttributes = null;
		try {
			bioAttributes = PropertiesUtil.getKeyValue("infantBioAttributes");
			bioAttList = JsonUtil.JsonObjArrayListParsing(identity, bioAttributes);
		} catch (Exception e) {
			logger.error("", e);
		}

		return bioAttList;
	}

	public List<String> exceptionList(String identity) {
		List<String> listException = new LinkedList<String>();
		String bioExceptionAttributes = null;
		try {
			bioExceptionAttributes = PropertiesUtil.getKeyValue("bioExceptionAttributes");

			listException = JsonUtil.JsonObjArrayListParsing(identity, bioExceptionAttributes);
		} catch (Exception e) {
			logger.error("", e);
		}

		return listException;
	}

	public void exceptionsFingerPrintSlabLeft(String idBioType, String idModality, String jsonContent, String subType) {

		logger.info("exceptionsFingerPrintSlabLeft");

		List<String> listException = null;
		Boolean flag = false;
		try {
			listException = exceptionList(jsonContent);
			// FINGERPRINT_SLAB_LEFT
			clickModality(idBioType, idModality);


			WaitForAsyncUtils.waitForFxEvents();
			if (listException.contains("leftIndex") && listException.contains("leftLittle")
					&& listException.contains("leftRing") && listException.contains("leftMiddle")) {
				clickExceptionAttribute("leftIndex");
				clickExceptionAttribute("leftLittle");
				clickExceptionAttribute("leftRing");
				clickExceptionAttribute("leftMiddle");
				flag = true;
			} else {
				if (listException.contains("leftIndex")) {
					clickExceptionAttribute("leftIndex");
				}
				if (listException.contains("leftLittle")) {
					clickExceptionAttribute("leftLittle");
				}
				if (listException.contains("leftRing")) {
					clickExceptionAttribute("leftRing");
				}
				if (listException.contains("leftMiddle")) {
					clickExceptionAttribute("leftMiddle");
				}
			}
			if (flag == false)
				clickScanBtn(idBioType, jsonContent, idModality);
		} catch (Exception e) {
			logger.error("", e);
		}
	}

	public void modalityScoreAttempt(String idBioType, String jsonContent, String idModality) {
		String type = null; // “Biometric Device”, “Fingerprint”, “Face”, “Iris”
		int bioCapattempvalue = 0;
		if (idModality.toLowerCase().contains("iris"))
			type = "Iris";
		else if (idModality.toLowerCase().contains("fingerprint"))
			type = "Finger";
		else if (idModality.toLowerCase().contains("face"))
			type = "Face";
		else
			type = "Biometric Device";

		try {
			bioCapattempvalue = Integer.parseInt(PropertiesUtil.getKeyValue("bioCaptureAttempts"));

		} catch (NumberFormatException e) {
			logger.error("", e);
		} catch (IOException e) {
			logger.error("", e);
		}

		try {
			bioCorrectionPage.setMDSprofile(type, JsonUtil.JsonObjParsing(jsonContent, "profile"));
		} catch (Exception e) {
			logger.error("", e);
		}
		try {
			String scanButtonId = getScanButtonId(idBioType);
			try {
				waitsUtil.waitForNode(scanButtonId);
			} catch (RuntimeException e) {
				logger.info("Skipping biometric scan for {} - scan button not on current screen", idModality);
				return;
			}

			for (int i = 1; i <= bioCapattempvalue; i++) {
				bioCorrectionPage.setMDSscore(type, JsonUtil.JsonObjParsing(jsonContent, "score" + i));

				try {
					if (waitsUtil.waitForNode(scanButtonId).isDisabled()) {
						logger.info("Retries used up before attempt {} for {}", i, idModality);
						break;
					}
				} catch (RuntimeException e) {
					logger.info("Scan button disappeared before attempt {} for {}", i, idModality);
					break;
				}

				clickScanBasedModality(scanButtonId);
				waitsUtil.clickNodeAssert(alertImage);
				waitsUtil.clickNodeAssert(success);

				int attempt = getAttemptSlap(idBioType);
				int quality = readQualityScoreSafe(idBioType, jsonContent, i);
				int threshold = readThresholdScoreSafe(idBioType, jsonContent);
				logger.info(idBioType + idModality + " ATTEMPT " + (attempt > 0 ? attempt : i));
				logger.info(idBioType + idModality + " SCORE " + quality);
				logger.info(idBioType + idModality + " THRESHOLD " + threshold);

				waitsUtil.clickNodeAssert(exit);

				if (quality <= 0 && threshold <= 0) {
					break;
				}
				if (quality >= threshold) {
					break;
				}

			}
		} catch (InterruptedException e) {
			logger.error("", e);
			Thread.currentThread().interrupt();
		} catch (Exception e) {
			logger.error("", e);
		}
	}

	public void clickScanBtn(String id, String identityJson, String idModality) {
		// Adding Logic for Bio quality capture based on threshold
		modalityScoreAttempt(id, identityJson, idModality);

		/*
		 * waitsUtil.clickNodeAssert(id + scanBtn); try {
		 * Thread.sleep(Long.parseLong(PropertiesUtil.getKeyValue("wait6"))); } catch
		 * (Exception e) { // TODO Auto-generated catch block e.printStackTrace(); }
		 * waitsUtil.clickNodeAssert(alertImage);
		 * 
		 * waitsUtil.clickNodeAssert(success); waitsUtil.clickNodeAssert(exit);
		 */
	}

	public void bioScan(String idBioType, String idModality, String jsonContent) {
		try {
			logger.info("bioScan");
			if (!isModalityAvailable(idBioType, idModality)) {
				logger.info("Skipping bioScan for {} - biometric screen not available", idModality);
				return;
			}
			clickModality(idBioType, idModality);
			WaitForAsyncUtils.waitForFxEvents();

			clickScanBtn(idBioType, jsonContent, idModality);
		}  catch (Exception e) {
			logger.error("", e);
		}

	}

	private void clickModality(String idBioType, String idModality) {

		Platform.runLater(new Runnable() {
			@Override
			public void run() {
				try {
					logger.info("clickModality = " + idModality);
					if (!idBioType.equals("#")) {
						Optional<Node> found = robot.lookup(idModality + "Button").tryQuery();
						if (found.isPresent() && found.get() instanceof Button button) {
							button.fire();
						} else {
							logger.info("Modality button not present: {}", idModality);
						}
					} else {
						waitsUtil.clickNodeAssert(idModality);
					}

				} catch (Exception e) {
					logger.error("", e);
				}

			}
		});
	}

	private void clickScanBasedModality(String idModality) {
		logger.info("clickModality = " + idModality);

		waitsUtil.clickNodeAssert(idModality);

	}

	private void clickScanBasedModality1(String idModality) {
		Platform.runLater(new Runnable() {
			@Override
			public void run() {
				try {
					logger.info("clickModality = " + idModality);
					/*
					 * HBox hbox = waitsUtil.lookupById(idModality);
					 * 
					 * Optional<Node> opNode = hbox.getChildren().stream() .filter(node -> (node
					 * instanceof Button) && ((Button)
					 * node).getId().equalsIgnoreCase(idModality.replace("#", "") + "Button"))
					 * .findFirst(); if (opNode.isPresent()) { ((Button) opNode.get()).fire(); }
					 */

					Button button = waitsUtil.lookupById(idModality);
					robot.moveTo(button);
					button.fire();

				} catch (Exception e) {
					logger.error("", e);
				}

			}
		});

	}

	/**
	 * Bio attributes in list
	 * 
	 * @param list
	 * @return
	 * @throws InterruptedException
	 * @throws IOException
	 */
	public void newRegbioUpload(String subtype, List<String> list, String id, String identity, String ageGroup) {

		try {

			logger.info("Bio attributes upload with List");

			List<String> listException = exceptionList(identity);
			if (listException == null) {
				listException = new ArrayList<>();
			}

// ================= IRIS =================
			if (hasIris(list) || hasIrisException(listException)) {

				if (hasIrisException(listException)) {
					exceptionsIrisDouble(id, id + IRIS_DOUBLE, identity, subtype);
				} else {
					bioScan(id, id + IRIS_DOUBLE, identity);
				}
			}

// ================= RIGHT HAND =================
			if (hasRightFingers(list) || hasRightFingerException(listException)) {

				if (hasRightFingerException(listException)) {
					exceptionsFingerPrintSlabRight(id, id + FINGERPRINT_SLAB_RIGHT, identity, subtype);
				} else {
					bioScan(id, id + FINGERPRINT_SLAB_RIGHT, identity);
				}
			}

// ================= LEFT HAND =================
			if (hasLeftFingers(list) || hasLeftFingerException(listException)) {

				if (hasLeftFingerException(listException)) {
					exceptionsFingerPrintSlabLeft(id, id + FINGERPRINT_SLAB_LEFT, identity, subtype);
				} else {
					bioScan(id, id + FINGERPRINT_SLAB_LEFT, identity);
				}
			}

// ================= THUMBS =================
			if (hasThumbs(list) || hasThumbException(listException)) {

				if (hasThumbException(listException)) {
					exceptionsFingerPrintSlabThumbs(id, id + FINGERPRINT_SLAB_THUMBS, identity, subtype);
				} else {
					bioScan(id, id + FINGERPRINT_SLAB_THUMBS, identity);
				}
			}

// ================= FACE =================
			if (hasFace(list)) {
				bioScan(id, id + FACE, identity);
			}

// ================= EXCEPTION PHOTO =================
			 if (!id.equals("#") && !listException.isEmpty()) {
		            bioScan(id, id + EXCEPTION_PHOTO, identity);
		      }

		} catch (Exception e) {
			logger.error("Bio upload failed", e);
		}
	}

	/**
	 * Marks a biometric exception on the visible image. Headless Monocle often has more than one
	 * node with the same id (applicant and introducer panes); click the visible one and fire the
	 * mouse handler the client listens to.
	 */
	private void clickExceptionAttribute(String attribute) {
		WaitForAsyncUtils.waitForFxEvents();
		Node node = waitsUtil.waitForFirstVisibleNode("#" + attribute, 15_000);
		robot.interact(() -> node.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0,
				MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, true, false, false, null)));
		WaitForAsyncUtils.waitForFxEvents();
		logger.info("Marked biometric exception {}", attribute);
	}

	private boolean hasIrisException(List<String> ex) {
		return ex.contains("leftEye") || ex.contains("rightEye");
	}

	private boolean hasRightFingerException(List<String> ex) {
		return ex.contains("rightIndex") || ex.contains("rightLittle") || ex.contains("rightRing")
				|| ex.contains("rightMiddle");
	}

	private boolean hasLeftFingerException(List<String> ex) {
		return ex.contains("leftIndex") || ex.contains("leftLittle") || ex.contains("leftRing")
				|| ex.contains("leftMiddle");
	}

	private boolean hasThumbException(List<String> ex) {
		return ex.contains("leftThumb") || ex.contains("rightThumb");
	}
	
	private boolean hasIris(List<String> list) throws IOException{
	    return list.contains(PropertiesUtil.getKeyValue("leftEye")) ||
	           list.contains(PropertiesUtil.getKeyValue("rightEye"));
	}
	
	private boolean hasRightFingers(List<String> list) throws IOException{
	    return list.contains(PropertiesUtil.getKeyValue("rightIndex")) ||
	           list.contains(PropertiesUtil.getKeyValue("rightLittle")) ||
	           list.contains(PropertiesUtil.getKeyValue("rightRing")) ||
	           list.contains(PropertiesUtil.getKeyValue("rightMiddle"));
	}
	
	private boolean hasLeftFingers(List<String> list) throws IOException{
	    return list.contains(PropertiesUtil.getKeyValue("leftIndex")) ||
	           list.contains(PropertiesUtil.getKeyValue("leftLittle")) ||
	           list.contains(PropertiesUtil.getKeyValue("leftRing")) ||
	           list.contains(PropertiesUtil.getKeyValue("leftMiddle"));
	}
	
	private boolean hasThumbs(List<String> list) throws IOException{
	    return list.contains(PropertiesUtil.getKeyValue("leftThumb")) ||
	           list.contains(PropertiesUtil.getKeyValue("rightThumb"));
	}
	
	private boolean hasFace(List<String> list) throws IOException {
	    return list.contains(PropertiesUtil.getKeyValue("face"));
	}

	private String getScanButtonId(String idBioType) {
		String idBioTypeScan = idBioType.equals("#") ? idBioType.concat("s") : idBioType.concat("S");
		return idBioTypeScan + scanBtn;
	}

	private boolean isNodePresent(String id) {
		Optional<Node> node = robot.lookup(id).tryQuery();
		return node.isPresent() && node.get().isVisible();
	}

	private boolean isModalityAvailable(String idBioType, String idModality) {
		if ("#".equals(idBioType)) {
			return isNodePresent(getScanButtonId(idBioType)) || isNodePresent(idModality);
		}
		return isNodePresent(getScanButtonId(idBioType)) || isNodePresent(idModality + "Button");
	}

	private Label lookupScoreLabel(String controlId) {
		Optional<Node> node = robot.lookup(controlId).tryQuery();
		if (node.isPresent() && node.get() instanceof Label) {
			return (Label) node.get();
		}
		return null;
	}

	private int readQualityScoreSafe(String idBioType, String jsonContent, int attempt) {
		try {
			idBioType = idBioType.equals("#") ? idBioType.concat("q") : idBioType.concat("Q");
			Label score = lookupScoreLabel(idBioType + qualityScore);
			if (score != null) {
				String val = score.getText().replace("%", "");
				if (!val.equalsIgnoreCase("")) {
					return Integer.parseInt(val);
				}
			}
			return Integer.parseInt(JsonUtil.JsonObjParsing(jsonContent, "score" + attempt));
		} catch (Exception e) {
			return 0;
		}
	}

	/** Threshold shown in the capture popup, e.g. "Threshold  60.0%". */
	private Integer popupThreshold() {
		for (Node node : robot.lookup("#thresholdLabel").queryAll()) {
			if (node instanceof Label && node.isVisible() && node.getScene() != null
					&& node.getScene().getWindow() != null && node.getScene().getWindow().isShowing()) {
				java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)")
						.matcher(((Label) node).getText());
				if (m.find()) {
					return (int) Math.ceil(Double.parseDouble(m.group(1)));
				}
			}
		}
		return null;
	}

	private int readThresholdScoreSafe(String idBioType, String jsonContent) {
		try {
			idBioType = idBioType.equals("#") ? idBioType.concat("t") : idBioType.concat("T");
			Label threshold = lookupScoreLabel(idBioType + thresholdScoreLabel);
			if (threshold != null) {
				String val = threshold.getText().replace("%", "");
				if (!val.equalsIgnoreCase("")) {
					return Integer.parseInt(val);
				}
			}
			Integer popupThreshold = popupThreshold();
			if (popupThreshold != null) {
				return popupThreshold;
			}
			return Integer.parseInt(JsonUtil.JsonObjParsing(jsonContent, "score1"));
		} catch (Exception e) {
			return 0;
		}
	}

	/**
	 * Verifies that captured biometric modalities remain available after navigating away
	 * from the biometric screen (e.g. after POE skip/delete on the documents screen).
	 */
	public void verifyCapturedBiometricsRetained(String identity, String bioFieldId) {
		List<String> bioAttributes = bioAttributeList(identity);
		List<String> listException = exceptionList(identity);
		if (listException == null) {
			listException = new ArrayList<>();
		}

		ExtentReportUtil.test1.info("Verifying biometric data retained on biometric page for field " + bioFieldId);
		scrollBiometricModalityListToTop();

		try {
			if (hasIris(bioAttributes)) {
				verifyModalityCaptureStatus(bioFieldId, IRIS_DOUBLE, "Iris biometrics",
						isIrisExceptionOnly(listException));
			}
			if (hasRightFingers(bioAttributes)) {
				verifyModalityCaptureStatus(bioFieldId, FINGERPRINT_SLAB_RIGHT, "Right hand biometrics",
						isRightFingerExceptionOnly(listException));
			}
			if (hasLeftFingers(bioAttributes)) {
				verifyModalityCaptureStatus(bioFieldId, FINGERPRINT_SLAB_LEFT, "Left hand biometrics",
						isLeftFingerExceptionOnly(listException));
			}
			if (hasThumbs(bioAttributes)) {
				verifyModalityCaptureStatus(bioFieldId, FINGERPRINT_SLAB_THUMBS, "Thumb biometrics",
						isThumbExceptionOnly(listException));
			}
			if (hasFace(bioAttributes)) {
				verifyModalityCaptureStatus(bioFieldId, FACE, "Face biometrics", false);
			}
			if (!listException.isEmpty()) {
				verifyModalityCaptureStatus(bioFieldId, EXCEPTION_PHOTO, "Exception photo", false);
			}
			ExtentReportUtil.test1.info("Biometric data and exception photo retained on biometric page");
		} catch (IOException e) {
			logger.error("Failed to verify retained biometric data", e);
			throw new AssertionError("Failed to verify retained biometric data", e);
		}
	}

	private void scrollBiometricModalityListToTop() {
		try {
			int scrollCount = Integer.parseInt(PropertiesUtil.getKeyValue("bioscroll"));
			for (int i = 0; i < scrollCount; i++) {
				robot.scroll(1, VerticalDirection.UP);
			}
			WaitForAsyncUtils.waitForFxEvents();
		} catch (Exception e) {
			logger.error("Failed to scroll biometric modality list to top", e);
		}
	}

	private boolean isIrisExceptionOnly(List<String> ex) {
		return ex.contains("leftEye") && ex.contains("rightEye");
	}

	private boolean isRightFingerExceptionOnly(List<String> ex) {
		return ex.contains("rightIndex") && ex.contains("rightLittle") && ex.contains("rightRing")
				&& ex.contains("rightMiddle");
	}

	private boolean isLeftFingerExceptionOnly(List<String> ex) {
		return ex.contains("leftIndex") && ex.contains("leftLittle") && ex.contains("leftRing")
				&& ex.contains("leftMiddle");
	}

	private boolean isThumbExceptionOnly(List<String> ex) {
		return ex.contains("leftThumb") && ex.contains("rightThumb");
	}

	private List<String> getModalityExceptionAttributeIds(String modality) {
		if (IRIS_DOUBLE.equals(modality)) {
			return List.of("leftEye", "rightEye");
		}
		if (FINGERPRINT_SLAB_RIGHT.equals(modality)) {
			return List.of("rightIndex", "rightLittle", "rightRing", "rightMiddle");
		}
		if (FINGERPRINT_SLAB_LEFT.equals(modality)) {
			return List.of("leftIndex", "leftLittle", "leftRing", "leftMiddle");
		}
		if (FINGERPRINT_SLAB_THUMBS.equals(modality)) {
			return List.of("leftThumb", "rightThumb");
		}
		return List.of();
	}

	private boolean hasRetainedExceptionSelection(String modality) {
		List<String> requiredIds = getModalityExceptionAttributeIds(modality);
		for (String attrId : requiredIds) {
			Optional<Node> node = robot.lookup("#" + attrId).tryQuery();
			if (node.isEmpty() || !(node.get() instanceof ImageView)) {
				return false;
			}
			if (((ImageView) node.get()).getOpacity() != 1.0) {
				return false;
			}
		}
		return !requiredIds.isEmpty();
	}

	private void verifyModalityCaptureStatus(String bioFieldId, String modality, String description,
			boolean exceptionOnly) {
		String buttonId = "#" + bioFieldId + modality + "Button";
		String paneId = "#" + bioFieldId + modality + "PANE";
		String modalitySelector = "#" + bioFieldId + modality;

		Node modalityButton = waitsUtil.waitForFirstVisibleNode(buttonId, 20_000);
		robot.moveTo(modalityButton);
		robot.clickOn(modalityButton);
		WaitForAsyncUtils.waitForFxEvents();

		Node completionMark = waitsUtil.waitForFirstVisibleNode(paneId, 20_000);
		boolean retained = exceptionOnly ? hasRetainedExceptionSelection(modality)
				: hasCapturedScore(bioFieldId, modalitySelector, completionMark);
		assertTrue(retained, description + " not retained on biometric page after document navigation");
		ExtentReportUtil.test1.info(description + " verified on biometric page");
	}

	/**
	 * Newer clients label the score per modality (e.g. individualBiometricsIRIS_DOUBLEQualityScore); older ones
	 * have one shared label (individualBiometricsQualityScore) and mark a captured modality with its PANE image.
	 */
	private boolean hasCapturedScore(String bioFieldId, String modalitySelector, Node completionMark) {
		Label perModality = lookupScoreLabel(modalitySelector + "Q" + qualityScore);
		if (perModality != null) {
			return getAttemptSlap(modalitySelector) > 0 || scoreOf(perModality) > 0;
		}
		Label shared = lookupScoreLabel("#" + bioFieldId + "Q" + qualityScore);
		if (shared != null && shared.isVisible() && scoreOf(shared) > 0) {
			return true;
		}
		return completionMark != null && completionMark.isVisible();
	}

	private int scoreOf(Label label) {
		String val = label.getText() == null ? "" : label.getText().replace("%", "").trim();
		try {
			return val.isEmpty() ? 0 : (int) Double.parseDouble(val);
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	public void infantbioUploadTBD(String idmod, List<String> list, String id, String identity) {
		// TODO Auto-generated method stub
		try {

			if (list.contains(PropertiesUtil.getKeyValue("leftEye"))
					|| list.contains(PropertiesUtil.getKeyValue("rightEye")))

				bioScan(id, id + IRIS_DOUBLE, identity);

			if (list.contains(PropertiesUtil.getKeyValue("rightIndex"))
					|| list.contains(PropertiesUtil.getKeyValue("rightLittle"))
					|| list.contains(PropertiesUtil.getKeyValue("rightRing"))
					|| list.contains(PropertiesUtil.getKeyValue("rightMiddle")))

				bioScan(id, id + FINGERPRINT_SLAB_RIGHT, identity);

			if (list.contains(PropertiesUtil.getKeyValue("leftIndex"))
					|| list.contains(PropertiesUtil.getKeyValue("leftLittle"))
					|| list.contains(PropertiesUtil.getKeyValue("leftRing"))
					|| list.contains(PropertiesUtil.getKeyValue("leftMiddle")))

				bioScan(id, id + FINGERPRINT_SLAB_LEFT, identity);

			if (list.contains(PropertiesUtil.getKeyValue("leftThumb"))
					|| list.contains(PropertiesUtil.getKeyValue("rightThumb")))
				bioScan(id, id + FINGERPRINT_SLAB_THUMBS, identity);

			if (list.contains(PropertiesUtil.getKeyValue("face")))
				bioScan(id, id + FACE, identity);

		} catch (IOException e) {
			logger.error("", e);
		}
	}

	/**
	 * Verifies that introducer biometrics shows FP, Iris, and Face options without exception photo.
	 */
	public void verifyIntroducerBioOptions(String bioFieldId) {
		ExtentReportUtil.test1.info(
				"Verifying introducer biometrics options for field " + bioFieldId
						+ " (FP, Iris, Face without exception photo)");
		verifyModalityOptionVisible(bioFieldId, IRIS_DOUBLE, "Introducer iris");
		verifyModalityOptionVisible(bioFieldId, FINGERPRINT_SLAB_RIGHT, "Introducer right hand fingerprints");
		verifyModalityOptionVisible(bioFieldId, FINGERPRINT_SLAB_LEFT, "Introducer left hand fingerprints");
		verifyModalityOptionVisible(bioFieldId, FINGERPRINT_SLAB_THUMBS, "Introducer thumb fingerprints");
		verifyModalityOptionVisible(bioFieldId, FACE, "Introducer face");
		verifyExceptionPhotoNotVisible(bioFieldId);
		ExtentReportUtil.test1.info(
				"Introducer biometrics options verified: FP, Iris and Face available; exception photo not shown");
	}

	private void verifyModalityOptionVisible(String bioFieldId, String modality, String description) {
		String buttonId = "#" + bioFieldId + modality + "Button";
		Optional<Node> node = robot.lookup(buttonId).tryQuery();
		assertTrue(node.isPresent() && node.get().isVisible(),
				description + " option should be visible for introducer biometrics");
		ExtentReportUtil.test1.info(description + " option verified for introducer");
	}

	private void verifyExceptionPhotoNotVisible(String bioFieldId) {
		String exceptionPhotoPaneId = "#" + bioFieldId + EXCEPTION_PHOTO;
		Optional<Node> pane = robot.lookup(exceptionPhotoPaneId).tryQuery();
		if (pane.isPresent()) {
			assertFalse(pane.get().isVisible(),
					"Exception photo option should not be visible for introducer biometrics");
		}
		String exceptionPhotoButtonId = "#" + bioFieldId + EXCEPTION_PHOTO + "Button";
		Optional<Node> button = robot.lookup(exceptionPhotoButtonId).tryQuery();
		if (button.isPresent()) {
			assertFalse(button.get().isVisible(),
					"Exception photo button should not be visible for introducer biometrics");
		}
	}

}
