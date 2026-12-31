package it.eng.connector.integration.multitenant;

import it.eng.connector.model.Role;
import it.eng.connector.model.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests verifying DCP Holder endpoints are gated off when {@code application.auth.dcp.enabled=false},
 * while {@code GET /api/v1/dcp/status} remains available.
 */
@TestPropertySource(properties = {
        "dcp.participant.resolver=path",
        "application.auth.dcp.enabled=false"
})
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.port=0")
class DcpHolderManagementDisabledIT extends AbstractTenantIsolationIT {

    private static RequestPostProcessor superAdmin() {
        return user(new User("urn:uuid:mgmt-disabled-super-admin", "Super", "Admin",
                "super-admin-disabled@mail.com", "password", true, false, false, Role.SUPER_ADMIN, null));
    }

    @Test
    @DisplayName("GET /api/v1/dcp/status returns disabled capabilities for ADMIN and SUPER_ADMIN")
    void statusEndpoint_returnsDisabledCapabilities() throws Exception {
        mockMvc.perform(get("/api/v1/dcp/status").with(adminOf(TENANT_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dcpEnabled", is(false)))
                .andExpect(jsonPath("$.holderEnabled", is(false)))
                .andExpect(jsonPath("$.defaultIssuerDid", is(nullValue())))
                .andExpect(jsonPath("$.tenantScopedAccess", is(false)));

        mockMvc.perform(get("/api/v1/dcp/status").with(superAdmin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dcpEnabled", is(false)))
                .andExpect(jsonPath("$.holderEnabled", is(false)))
                .andExpect(jsonPath("$.defaultIssuerDid", is(nullValue())))
                .andExpect(jsonPath("$.tenantScopedAccess", is(false)));
    }

    @Test
    @DisplayName("Holder management endpoints return 404 when DCP is disabled")
    void holderEndpoints_returnNotFoundWhenDcpDisabled() throws Exception {
        mockMvc.perform(get("/api/v1/dcp/did").with(adminOf(TENANT_A)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/dcp/requests").with(adminOf(TENANT_A)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/dcp/credentials").with(adminOf(TENANT_A)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/dcp/keys/rotate").with(adminOf(TENANT_A)))
                .andExpect(status().isNotFound());
    }
}
