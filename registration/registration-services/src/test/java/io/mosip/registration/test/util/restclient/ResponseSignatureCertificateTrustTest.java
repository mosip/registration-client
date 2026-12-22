package io.mosip.registration.test.util.restclient;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.mosip.kernel.core.util.CryptoUtil;
import io.mosip.kernel.cryptomanager.util.CryptomanagerUtils;
import io.mosip.kernel.keymanagerservice.dto.KeyPairGenerateResponseDto;
import io.mosip.kernel.keymanagerservice.dto.UploadCertificateRequestDto;
import io.mosip.kernel.keymanagerservice.service.KeymanagerService;
import io.mosip.kernel.keymanagerservice.util.KeymanagerUtil;
import io.mosip.kernel.signature.dto.JWTSignatureVerifyRequestDto;
import io.mosip.kernel.signature.dto.JWTSignatureVerifyResponseDto;
import io.mosip.kernel.signature.service.SignatureService;
import io.mosip.registration.constants.RegistrationConstants;
import io.mosip.registration.context.ApplicationContext;
import io.mosip.registration.repositories.FileSignatureRepository;
import io.mosip.registration.service.sync.impl.PublicKeySyncImpl;
import io.mosip.registration.util.advice.ResponseSignatureAdvice;
import io.mosip.registration.util.restclient.RequestHTTPDTO;
import io.mosip.registration.util.restclient.RestClientUtil;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.aspectj.lang.JoinPoint;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Tests for #859: ensures signing certificate cannot be overwritten before
 * signature verification succeeds against the currently stored trusted certificate.
 */
public class ResponseSignatureCertificateTrustTest {

    private Map<String, String> certStore;
    private KeymanagerService keymanagerService;
    private SignatureService signatureService;
    private PublicKeySyncImpl publicKeySync;
    private ResponseSignatureAdvice advice;
    private RestClientUtil restClientUtil;

    private KeyPair keyA;
    private String certAPem;
    private KeyPair keyB;
    private String certBPem;
    private String storeKey;

    @BeforeEach
    void setup() throws Exception {
        certStore = new ConcurrentHashMap<>();
        storeKey = RegistrationConstants.RESPONSE_SIGNATURE_PUBLIC_KEY_APP_ID + "/"
                + RegistrationConstants.RESPONSE_SIGNATURE_PUBLIC_KEY_REF_ID;

        keyA = generateRsaKeyPair();
        certAPem = generateSelfSignedPem(keyA, "CN=Synthetic-Signer-A");
        keyB = generateRsaKeyPair();
        certBPem = generateSelfSignedPem(keyB, "CN=Synthetic-Signer-B");

        keymanagerService = mock(KeymanagerService.class);
        when(keymanagerService.getCertificate(any(), any())).thenAnswer(inv -> {
            String appId = inv.getArgument(0);
            Optional<String> refId = inv.getArgument(1);
            String key = appId + "/" + refId.orElse("");
            String cert = certStore.get(key);
            if (cert == null) {
                throw new RuntimeException("KER-KMS-002: Certificate not found");
            }
            KeyPairGenerateResponseDto dto = new KeyPairGenerateResponseDto();
            dto.setCertificate(cert);
            return dto;
        });
        when(keymanagerService.uploadOtherDomainCertificate(any(UploadCertificateRequestDto.class))).thenAnswer(inv -> {
            UploadCertificateRequestDto req = inv.getArgument(0);
            certStore.put(req.getApplicationId() + "/" + req.getReferenceId(), req.getCertificateData());
            return null;
        });

        signatureService = mock(SignatureService.class);
        when(signatureService.jwtVerify(any(JWTSignatureVerifyRequestDto.class))).thenAnswer(inv -> {
            JWTSignatureVerifyRequestDto req = inv.getArgument(0);
            JWTSignatureVerifyResponseDto resp = new JWTSignatureVerifyResponseDto();
            resp.setSignatureValid(verifyDetachedJws(req.getJwtSignatureData(), req.getActualData(), req.getCertificateData()));
            return resp;
        });

        publicKeySync = new PublicKeySyncImpl();
        ReflectionTestUtils.setField(publicKeySync, "keymanagerService", keymanagerService);
        ReflectionTestUtils.setField(publicKeySync, "keymanagerUtil", new KeymanagerUtil());
        ReflectionTestUtils.setField(publicKeySync, "cryptomanagerUtils", new CryptomanagerUtils());
        ReflectionTestUtils.setField(publicKeySync, "signRefId", "SIGN");

        advice = new ResponseSignatureAdvice();
        ReflectionTestUtils.setField(advice, "signatureService", signatureService);
        ReflectionTestUtils.setField(advice, "keymanagerService", keymanagerService);
        ReflectionTestUtils.setField(advice, "publicKeySync", publicKeySync);
        ReflectionTestUtils.setField(advice, "fileSignatureRepository", mock(FileSignatureRepository.class));
        ReflectionTestUtils.setField(advice, "signRefId", "SIGN");

        restClientUtil = new RestClientUtil();
        ReflectionTestUtils.setField(restClientUtil, "plainRestTemplate", new RestTemplate());
        ReflectionTestUtils.setField(restClientUtil, "fileSignatureRepository", mock(FileSignatureRepository.class));

        ApplicationContext.getInstance();
        ApplicationContext.map().put(RegistrationConstants.HTTP_API_READ_TIMEOUT, "5000");
        ApplicationContext.map().put(RegistrationConstants.HTTP_API_WRITE_TIMEOUT, "5000");
    }

    @Test
    void untrustedCertSignedByNewKey_isRejectedWhenTrustedCertAlreadyStored() throws Exception {
        certStore.put(storeKey, certAPem);

        try (MockWebServer server = new MockWebServer()) {
            String certBody = new ObjectMapper().writeValueAsString(Map.of("response", Map.of("certificate", certBPem)));
            server.enqueue(new MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .addHeader("response-signature", signDetachedJws(certBody, keyB.getPrivate()))
                    .setBody(certBody));
            server.start();

            Map<String, Object> result = invokeThroughAdvice(
                    server.url("/v1/syncdata/getCertificate?applicationId=KERNEL&referenceId=SIGN").toString());

            assertEquals(certAPem, certStore.get(storeKey), "Stored trusted certificate must remain unchanged");
            assertTrue(((Map<?, ?>) result.get(RegistrationConstants.REST_RESPONSE_BODY)).isEmpty(),
                    "Response body must be cleared on invalid signature");
        }
    }

    @Test
    void firstSync_emptyStore_persistsInitialCertWithTofuWarning() throws Exception {
        assertNull(certStore.get(storeKey));

        Logger adviceLogger = (Logger) LoggerFactory.getLogger(ResponseSignatureAdvice.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        adviceLogger.addAppender(appender);

        try (MockWebServer server = new MockWebServer()) {
            String certBody = new ObjectMapper().writeValueAsString(Map.of("response", Map.of("certificate", certAPem)));
            server.enqueue(new MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .addHeader("response-signature", signDetachedJws(certBody, keyA.getPrivate()))
                    .setBody(certBody));
            server.start();

            Map<String, Object> result = invokeThroughAdvice(
                    server.url("/v1/syncdata/getCertificate?applicationId=KERNEL&referenceId=SIGN").toString());

            assertEquals(certAPem, certStore.get(storeKey), "First sync should persist initial certificate");
            assertFalse(((Map<?, ?>) result.get(RegistrationConstants.REST_RESPONSE_BODY)).isEmpty());
            assertTrue(appender.list.stream().anyMatch(e ->
                    e.getLevel() == Level.WARN && e.getFormattedMessage().contains("TOFU")),
                    "TOFU warning must be logged on first sync");
        } finally {
            adviceLogger.detachAppender(appender);
        }
    }

    @Test
    void noCertAndMalformedCertResponses_areRejectedAndStoreUnchanged() throws Exception {
        certStore.put(storeKey, certAPem);

        try (MockWebServer server = new MockWebServer()) {
            String noCertBody = new ObjectMapper().writeValueAsString(Map.of("response", Map.of("other", "val")));
            server.enqueue(new MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .addHeader("response-signature", signDetachedJws(noCertBody, keyB.getPrivate()))
                    .setBody(noCertBody));

            String malformedCertBody = new ObjectMapper().writeValueAsString(Map.of("response", Map.of("certificate", "MALFORMED-CERT")));
            server.enqueue(new MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .addHeader("response-signature", signDetachedJws(malformedCertBody, keyB.getPrivate()))
                    .setBody(malformedCertBody));
            server.start();

            Map<String, Object> res1 = invokeThroughAdvice(
                    server.url("/v1/syncdata/getCertificate?applicationId=KERNEL&referenceId=SIGN").toString());
            assertTrue(((Map<?, ?>) res1.get(RegistrationConstants.REST_RESPONSE_BODY)).isEmpty());
            assertEquals(certAPem, certStore.get(storeKey));

            Map<String, Object> res2 = invokeThroughAdvice(
                    server.url("/v1/syncdata/getCertificate?applicationId=KERNEL&referenceId=SIGN").toString());
            assertTrue(((Map<?, ?>) res2.get(RegistrationConstants.REST_RESPONSE_BODY)).isEmpty());
            assertEquals(certAPem, certStore.get(storeKey));
        }
    }

    @Test
    void directSaveSignPublicKey_refusesUnverifiedOverwriteOfExistingCert() {
        certStore.put(storeKey, certAPem);

        assertThrows(SecurityException.class, () -> publicKeySync.saveSignPublicKey(certBPem));
        assertThrows(SecurityException.class, () -> publicKeySync.saveSignPublicKey(certBPem, false));
        assertEquals(certAPem, certStore.get(storeKey));
    }

    @Test
    void happyPath_firstSyncAndSubsequentSyncWithLegitimateCert_bothSucceed() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            String certBody = new ObjectMapper().writeValueAsString(Map.of("response", Map.of("certificate", certAPem)));
            String sigCertA = signDetachedJws(certBody, keyA.getPrivate());

            String syncBody = new ObjectMapper().writeValueAsString(Map.of("response", Map.of("status", "OK")));
            String sigSyncA = signDetachedJws(syncBody, keyA.getPrivate());

            // 1. First sync (empty store)
            server.enqueue(new MockResponse().setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .addHeader("response-signature", sigCertA)
                    .setBody(certBody));
            // 2. Subsequent getCertificate with same cert A
            server.enqueue(new MockResponse().setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .addHeader("response-signature", sigCertA)
                    .setBody(certBody));
            // 3. Subsequent masterdata sync signed by key A
            server.enqueue(new MockResponse().setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .addHeader("response-signature", sigSyncA)
                    .setBody(syncBody));
            server.start();

            Map<String, Object> r1 = invokeThroughAdvice(
                    server.url("/v1/syncdata/getCertificate?applicationId=KERNEL&referenceId=SIGN").toString());
            assertFalse(((Map<?, ?>) r1.get(RegistrationConstants.REST_RESPONSE_BODY)).isEmpty());
            assertEquals(certAPem, certStore.get(storeKey));

            Map<String, Object> r2 = invokeThroughAdvice(
                    server.url("/v1/syncdata/getCertificate?applicationId=KERNEL&referenceId=SIGN").toString());
            assertFalse(((Map<?, ?>) r2.get(RegistrationConstants.REST_RESPONSE_BODY)).isEmpty());

            Map<String, Object> r3 = invokeThroughAdvice(
                    server.url("/v1/syncdata/v2/clientsettings").toString());
            assertFalse(((Map<?, ?>) r3.get(RegistrationConstants.REST_RESPONSE_BODY)).isEmpty());
        }
    }

    private Map<String, Object> invokeThroughAdvice(String url) throws Exception {
        RequestHTTPDTO req = new RequestHTTPDTO();
        req.setUri(new URI(url));
        req.setHttpMethod(HttpMethod.GET);
        req.setHttpHeaders(new HttpHeaders());
        req.setHttpEntity(new org.springframework.http.HttpEntity<>(req.getHttpHeaders()));
        req.setClazz(LinkedHashMap.class);
        req.setIsSignRequired(true);

        Map<String, Object> rawResult = restClientUtil.invokeURL(req);
        JoinPoint jp = mock(JoinPoint.class);
        when(jp.getArgs()).thenReturn(new Object[]{req});
        return advice.responseSignatureValidation(jp, rawResult);
    }

    private static KeyPair generateRsaKeyPair() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        return kpg.generateKeyPair();
    }

    private static String generateSelfSignedPem(KeyPair kp, String dn) throws Exception {
        long now = System.currentTimeMillis();
        X500Name name = new X500Name(dn);
        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                name, BigInteger.valueOf(now), new Date(now - 60_000L), new Date(now + 86_400_000L), name, kp.getPublic());
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(kp.getPrivate());
        X509Certificate cert = new JcaX509CertificateConverter().getCertificate(builder.build(signer));
        return "-----BEGIN CERTIFICATE-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8)).encodeToString(cert.getEncoded())
                + "\n-----END CERTIFICATE-----";
    }

    private static String signDetachedJws(String payloadJson, PrivateKey privateKey) throws Exception {
        String headerB64 = CryptoUtil.encodeToURLSafeBase64("{\"alg\":\"RS256\"}".getBytes(StandardCharsets.UTF_8));
        String payloadB64 = CryptoUtil.encodeToURLSafeBase64(payloadJson.getBytes(StandardCharsets.UTF_8));
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(privateKey);
        sig.update((headerB64 + "." + payloadB64).getBytes(StandardCharsets.UTF_8));
        return headerB64 + ".." + CryptoUtil.encodeToURLSafeBase64(sig.sign());
    }

    private static boolean verifyDetachedJws(String jwtSig, String actualDataB64, String certPem) {
        try {
            String[] parts = jwtSig.split("\\.");
            if (parts.length != 3) return false;
            byte[] sigBytes = Base64.getUrlDecoder().decode(parts[2]);
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            X509Certificate cert = (X509Certificate) cf.generateCertificate(
                    new ByteArrayInputStream(certPem.getBytes(StandardCharsets.UTF_8)));
            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initVerify(cert.getPublicKey());
            sig.update((parts[0] + "." + actualDataB64).getBytes(StandardCharsets.UTF_8));
            return sig.verify(sigBytes);
        } catch (Exception e) {
            return false;
        }
    }
}
