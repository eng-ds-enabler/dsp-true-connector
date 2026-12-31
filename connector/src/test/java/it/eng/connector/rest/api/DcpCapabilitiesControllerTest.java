package it.eng.connector.rest.api;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DcpCapabilitiesControllerTest {

    @Test
    @DisplayName("GET /api/v1/dcp/status returns enabled capabilities when DCP and holder are enabled")
    void getStatus_returnsEnabledCapabilities() throws Exception {
        MockEnvironment env = new MockEnvironment()
                .withProperty("application.auth.dcp.enabled", "true")
                .withProperty("dcp.holder.enabled", "true")
                .withProperty("dcp.issuer.location", "did:web:issuer.example.com");
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new DcpCapabilitiesController(env)).build();

        mockMvc.perform(get("/api/v1/dcp/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dcpEnabled", is(true)))
                .andExpect(jsonPath("$.holderEnabled", is(true)))
                .andExpect(jsonPath("$.defaultIssuerDid", is("did:web:issuer.example.com")))
                .andExpect(jsonPath("$.tenantScopedAccess", is(true)));
    }

    @Test
    @DisplayName("GET /api/v1/dcp/status returns disabled capabilities when DCP is disabled")
    void getStatus_returnsDisabledCapabilities() throws Exception {
        MockEnvironment env = new MockEnvironment()
                .withProperty("application.auth.dcp.enabled", "false")
                .withProperty("dcp.holder.enabled", "false")
                .withProperty("dcp.issuer.location", "did:web:issuer.example.com");
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new DcpCapabilitiesController(env)).build();

        mockMvc.perform(get("/api/v1/dcp/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dcpEnabled", is(false)))
                .andExpect(jsonPath("$.holderEnabled", is(false)))
                .andExpect(jsonPath("$.defaultIssuerDid", is(nullValue())))
                .andExpect(jsonPath("$.tenantScopedAccess", is(false)));
    }
}
