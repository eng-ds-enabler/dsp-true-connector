package it.eng.dcp.issuer.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import it.eng.dcp.common.model.CredentialRequestMessage;
import it.eng.dcp.common.model.CredentialRequestMessage.CredentialReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.context.annotation.Bean;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests of the Issuer filter chains (the default chains of the DCP library) with administration users configured.
 *
 * <p>The administration API ({@code /api/issuer/**}) needs HTTP Basic and {@code DCP_ISSUER_ADMIN};
 * the DCP protocol endpoints, DID documents at their configured DID paths, and health stay reachable without
 * Basic credentials.
 */
public class IssuerSecurityIT extends BaseIssuerIntegrationTest {

    @TestConfiguration
    static class HealthDetailsConfiguration {

        @Bean
        HealthIndicator testHealthDetails() {
            return () -> Health.up().withDetail("databaseVersion", "test").build();
        }
    }

    private static final String APPROVE_PATH = "/api/issuer/requests/unknown-request/approve";
    private static final String REJECT_PATH = "/api/issuer/requests/unknown-request/reject";
    private static final String ROTATE_PATH = "/api/issuer/key/rotate";
    private static final String REJECT_BODY = "{\"reason\":\"test\"}";

    @Autowired
    private ObjectMapper objectMapper;

    @ParameterizedTest(name = "POST {0} without credentials")
    @ValueSource(strings = {APPROVE_PATH, REJECT_PATH, ROTATE_PATH, "/api/issuer/not-yet-mapped"})
    @DisplayName("Administration endpoints answer 401 with a Basic challenge without credentials")
    void adminEndpoint_noCredentials_returns401(String path) throws Exception {
        mockMvc.perform(post(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REJECT_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("Basic")));
    }

    @ParameterizedTest(name = "POST {0} with a wrong password")
    @ValueSource(strings = {APPROVE_PATH, REJECT_PATH, ROTATE_PATH})
    @DisplayName("Administration endpoints answer 401 for a wrong password")
    void adminEndpoint_wrongPassword_returns401(String path) throws Exception {
        mockMvc.perform(post(path)
                        .with(httpBasic(ADMIN_USERNAME, "wrong-password"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REJECT_BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Administration endpoints answer 401 for an unknown user")
    void adminEndpoint_unknownUser_returns401() throws Exception {
        mockMvc.perform(post(ROTATE_PATH).with(httpBasic("unknown-user", ADMIN_PASSWORD)))
                .andExpect(status().isUnauthorized());
        verify(keyProvider, never()).rotate(any());
    }

    @Test
    @DisplayName("Issuer admin lockout is isolated by username and IP and resets after successful authentication")
    void adminEndpoint_failedLogins_lockOutOnlyMatchingUsernameAndIp() throws Exception {
        when(keyProvider.rotate(any())).thenReturn("issuer-rotated");
        String lockedIp = "198.51.100.31";
        for (int attempt = 0; attempt < 5; attempt++) {
            mockMvc.perform(post(ROTATE_PATH)
                            .with(httpBasic(ADMIN_USERNAME, "wrong-password"))
                            .with(remoteAddress(lockedIp)))
                    .andExpect(status().isUnauthorized());
        }
        mockMvc.perform(post(ROTATE_PATH)
                        .with(httpBasic(ADMIN_USERNAME, "wrong-password"))
                        .with(remoteAddress(lockedIp)))
                .andExpect(status().isTooManyRequests());

        mockMvc.perform(post(ROTATE_PATH)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD))
                        .with(remoteAddress("198.51.100.32")))
                .andExpect(status().isOk());
        mockMvc.perform(post(ROTATE_PATH)
                        .with(httpBasic(OTHER_ADMIN_USERNAME, OTHER_ADMIN_PASSWORD))
                        .with(remoteAddress(lockedIp)))
                .andExpect(status().isOk());

        String resetIp = "198.51.100.33";
        for (int attempt = 0; attempt < 4; attempt++) {
            mockMvc.perform(post(ROTATE_PATH)
                            .with(httpBasic(ADMIN_USERNAME, "wrong-password"))
                            .with(remoteAddress(resetIp)))
                    .andExpect(status().isUnauthorized());
        }
        mockMvc.perform(post(ROTATE_PATH)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD))
                        .with(remoteAddress(resetIp)))
                .andExpect(status().isOk());
        for (int attempt = 0; attempt < 5; attempt++) {
            mockMvc.perform(post(ROTATE_PATH)
                            .with(httpBasic(ADMIN_USERNAME, "wrong-password"))
                            .with(remoteAddress(resetIp)))
                    .andExpect(status().isUnauthorized());
        }
        mockMvc.perform(post(ROTATE_PATH)
                        .with(httpBasic(ADMIN_USERNAME, "wrong-password"))
                        .with(remoteAddress(resetIp)))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    @DisplayName("Administration endpoints ignore a Bearer token and answer 401")
    void adminEndpoint_bearerToken_returns401() throws Exception {
        mockMvc.perform(post(ROTATE_PATH).header(HttpHeaders.AUTHORIZATION, "Bearer some-dcp-token"))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest(name = "POST {0} as a user without DCP_ISSUER_ADMIN")
    @ValueSource(strings = {APPROVE_PATH, REJECT_PATH, ROTATE_PATH})
    @DisplayName("Administration endpoints answer 403 for a user without the DCP_ISSUER_ADMIN authority")
    void adminEndpoint_wrongAuthority_returns403(String path) throws Exception {
        mockMvc.perform(post(path)
                        .with(httpBasic(NON_ADMIN_USERNAME, NON_ADMIN_PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REJECT_BODY))
                .andExpect(status().isForbidden());
        verify(keyProvider, never()).rotate(any());
    }

    @Test
    @DisplayName("Key rotation succeeds for an administrator and creates no session")
    void rotateKey_admin_returns200() throws Exception {
        when(keyProvider.rotate(any())).thenReturn("issuer-rotated");

        String setCookie = mockMvc.perform(post(ROTATE_PATH).with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("issuer-rotated")))
                .andReturn()
                .getResponse()
                .getHeader(HttpHeaders.SET_COOKIE);

        assertNull(setCookie);
        verify(keyProvider).rotate(any());
    }

    @Test
    @DisplayName("Approve and reject reach the controller for an administrator")
    void approveAndReject_admin_reachController() throws Exception {
        mockMvc.perform(post(APPROVE_PATH)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
        mockMvc.perform(post(REJECT_PATH)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REJECT_BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
    }

    @Test
    @DisplayName("DCP protocol endpoints keep their token check and ignore Basic credentials")
    void dcpEndpoints_basicCredentials_stillNeedDcpToken() throws Exception {
        mockMvc.perform(get("/issuer/metadata"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("unauthorized"));
        mockMvc.perform(get("/issuer/metadata").with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("unauthorized"));
        mockMvc.perform(get("/issuer/requests/{requestId}", "unknown-request"))
                .andExpect(status().isUnauthorized());
        CredentialRequestMessage requestMessage = CredentialRequestMessage.Builder.newInstance()
                .holderPid("did:web:localhost:holder")
                .credentials(List.of(CredentialReference.Builder.newInstance().id("MembershipCredential").build()))
                .build();
        mockMvc.perform(post("/issuer/credentials")
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(requestMessage)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("unauthorized"));
    }

    @ParameterizedTest(name = "GET {0} anonymously")
    @ValueSource(strings = {"/.well-known/did.json", "/issuer/did.json", "/issuer/.well-known/did.json", "/actuator/health"})
    @DisplayName("DID documents and health are public")
    void publicEndpoints_anonymous_return200(String path) throws Exception {
        mockMvc.perform(get(path).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Anonymous health checks expose only the status")
    void healthEndpoint_anonymous_hidesDetails() throws Exception {
        mockMvc.perform(get("/actuator/health").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    @DisplayName("A DID document path below /api/issuer is not challenged by the administration chain")
    void didDocumentBelowAdminPath_anonymous_notChallenged() throws Exception {
        mockMvc.perform(get("/api/issuer/did.json"))
                .andExpect(status().isNotFound())
                .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE));
    }

    @Test
    @DisplayName("Actuator endpoints ending in /did.json are still denied")
    void actuatorDidJsonPath_anonymous_isDenied() throws Exception {
        mockMvc.perform(get("/actuator/env/did.json"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Paths outside the known zones are denied")
    void unknownPath_anonymous_isDenied() throws Exception {
        mockMvc.perform(get("/some/other/path"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /api/issuer/auth/me returns the authenticated administrator profile")
    void authMe_validAdmin_returnsProfile() throws Exception {
        mockMvc.perform(get("/api/issuer/auth/me")
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD))
                        .header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(ADMIN_USERNAME))
                .andExpect(jsonPath("$.authorities[0]").value("DCP_ISSUER_ADMIN"));
    }

    @Test
    @DisplayName("GET /api/issuer/auth/me suppresses WWW-Authenticate for XMLHttpRequest callers")
    void authMe_xhrWrongCredentials_returns401WithoutBasicChallenge() throws Exception {
        mockMvc.perform(get("/api/issuer/auth/me")
                        .with(httpBasic(ADMIN_USERNAME, "wrong-password"))
                        .header("X-Requested-With", "XMLHttpRequest")
                        .with(remoteAddress("198.51.100.40")))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE));
    }

    private static RequestPostProcessor remoteAddress(String address) {
        return request -> {
            request.setRemoteAddr(address);
            return request;
        };
    }
}
