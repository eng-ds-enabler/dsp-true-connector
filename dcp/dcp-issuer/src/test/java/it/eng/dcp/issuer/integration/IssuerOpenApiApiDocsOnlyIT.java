package it.eng.dcp.issuer.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies that OpenAPI JSON groups are available when {@code springdoc.api-docs.enabled=true} even when Swagger UI is
 * disabled.
 */
@TestPropertySource(properties = {
        "springdoc.api-docs.enabled=true",
        "springdoc.swagger-ui.enabled=false"
})
class IssuerOpenApiApiDocsOnlyIT extends BaseIssuerIntegrationTest {

    @Test
    @DisplayName("OpenAPI JSON groups return 200 when api-docs is enabled and swagger-ui is disabled")
    void apiDocsGroups_enabledWithoutSwaggerUi_return200() throws Exception {
        mockMvc.perform(get("/v3/api-docs/issuer-admin-api"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/v3/api-docs/dcp-protocol"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Swagger UI remains denied when springdoc.swagger-ui.enabled=false")
    void swaggerUi_disabled_isDenied() throws Exception {
        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isForbidden());
    }
}
