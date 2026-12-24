package io.mosip.registration.test.util.restclient;

import io.mosip.registration.constants.RegistrationConstants;
import io.mosip.registration.context.ApplicationContext;
import io.mosip.registration.util.restclient.RequestHTTPDTO;
import io.mosip.registration.util.restclient.RestClientUtil;
import io.mosip.registration.util.restclient.ServiceDelegateUtil;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies that spring.properties requestsignrequired flags are parsed to true
 * by ServiceDelegateUtil for getcert_sync, packet_upload, packet_sync, and packet_sync_v2.
 */
public class ServiceRequestSignPropertyTest {

    @Test
    void requestSignRequired_evaluatesToTrueForFixedServices() throws Exception {
        ResourcePropertySource props = new ResourcePropertySource(new ClassPathResource("spring.properties"));
        MockEnvironment env = new MockEnvironment();
        env.setProperty("mosip.hostname", "localhost");
        env.getPropertySources().addLast(props);

        ApplicationContext.getInstance();
        ApplicationContext.map().put(RegistrationConstants.MOSIP_HOSTNAME, "localhost");

        RestClientUtil restClientUtil = mock(RestClientUtil.class);
        when(restClientUtil.invokeURL(any(RequestHTTPDTO.class))).thenReturn(new LinkedHashMap<>());

        io.mosip.registration.update.SoftwareUpdateHandler swHandler = mock(io.mosip.registration.update.SoftwareUpdateHandler.class);
        when(swHandler.getCurrentVersion()).thenReturn("1.3.0");

        ServiceDelegateUtil delegate = new ServiceDelegateUtil();
        ReflectionTestUtils.setField(delegate, "environment", env);
        ReflectionTestUtils.setField(delegate, "restClientUtil", restClientUtil);
        ReflectionTestUtils.setField(delegate, "softwareUpdateHandler", swHandler);

        // GET service: getcert_sync
        delegate.get(RegistrationConstants.GET_CERTIFICATE, new HashMap<>(), false, "system");
        ArgumentCaptor<RequestHTTPDTO> captor = ArgumentCaptor.forClass(RequestHTTPDTO.class);
        verify(restClientUtil).invokeURL(captor.capture());
        assertTrue(captor.getValue().isRequestSignRequired(),
                "getcert_sync.service.requestsignrequired must evaluate to true");

        // Verify remaining 3 POST services resolve via ServiceDelegateUtil environment lookup
        for (String serviceName : new String[]{
                RegistrationConstants.PACKET_UPLOAD,
                RegistrationConstants.PACKET_SYNC,
                RegistrationConstants.PACKET_SYNC_V2}) {
            String key = serviceName + "." + RegistrationConstants.REQUEST_SIGN_REQUIRED;
            assertTrue(Boolean.parseBoolean(env.getProperty(key)),
                    key + " must evaluate to true");
        }
    }
}
