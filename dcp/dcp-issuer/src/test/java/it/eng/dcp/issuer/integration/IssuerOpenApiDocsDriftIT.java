package it.eng.dcp.issuer.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies the DCP Issuer OpenAPI groups, YAML-backed descriptions, tags, and security schemes.
 */
@TestPropertySource(properties = {
        "springdoc.api-docs.enabled=true",
        "springdoc.swagger-ui.enabled=true"
})
class IssuerOpenApiDocsDriftIT extends BaseIssuerIntegrationTest {

    private static final String ADMIN_GROUP_ENDPOINT = "/v3/api-docs/issuer-admin-api";
    private static final String PROTOCOL_GROUP_ENDPOINT = "/v3/api-docs/dcp-protocol";

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("Swagger UI is accessible when springdoc.swagger-ui.enabled=true")
    void swaggerUi_enabled_returns200() throws Exception {
        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Issuer admin API group exposes all /api/issuer/** operations with basicAuth and YAML metadata")
    void issuerAdminApiGroup_exposesDocumentedAdminEndpoints() throws Exception {
        JsonNode openApi = readOpenApi(ADMIN_GROUP_ENDPOINT);
        JsonNode paths = openApi.path("paths");

        Set<String> expectedPaths = Set.of(
                "/api/issuer/auth/me",
                "/api/issuer/requests",
                "/api/issuer/requests/{requestId}",
                "/api/issuer/requests/{requestId}/approve",
                "/api/issuer/requests/{requestId}/reject",
                "/api/issuer/status-lists",
                "/api/issuer/status-lists/{listId}",
                "/api/issuer/status-lists/{listId}/entries/{index}/revoke",
                "/api/issuer/metadata",
                "/api/issuer/audit",
                "/api/issuer/key",
                "/api/issuer/key/rotate",
                "/api/issuer/credentials",
                "/api/issuer/credentials/options",
                "/api/issuer/credentials/{id}",
                "/api/issuer/credentials/{id}/issued",
                "/api/issuer/credentials/{id}/activate",
                "/api/issuer/credentials/{id}/deactivate");

        assertEquals(expectedPaths, fieldNames(paths));
        assertTrue(openApi.path("components").path("securitySchemes").has("basicAuth"));

        for (String path : expectedPaths) {
            paths.path(path).fields().forEachRemaining(entry -> {
                JsonNode operation = entry.getValue();
                assertFalse(operation.path("summary").asText().isBlank(), "Missing summary for " + path);
                assertFalse(operation.path("description").asText().isBlank(), "Missing description for " + path);
                assertEquals(1, operation.path("tags").size(), "Expected single configured tag for " + path);
                assertTrue(hasSecurityScheme(operation, "basicAuth"),
                        "Expected basicAuth security requirement on " + path);
            });
        }
        assertAllTagsHaveDescriptions(openApi);

        JsonNode listKeys200 = paths.path("/api/issuer/key").path("get").path("responses").path("200");
        assertFalse(listKeys200.path("description").asText().isBlank(),
                "Expected YAML description on GET /api/issuer/key 200 response");
        assertTrue(listKeys200.path("content").path("application/json").has("schema"),
                "Expected generated response schema to be preserved on GET /api/issuer/key 200 response");
    }

    @Test
    @DisplayName("DCP protocol group exposes protocol, status list, and DID endpoints with correct security")
    void dcpProtocolGroup_exposesDocumentedProtocolEndpoints() throws Exception {
        JsonNode openApi = readOpenApi(PROTOCOL_GROUP_ENDPOINT);
        JsonNode paths = openApi.path("paths");

        Set<String> expectedPaths = Set.of(
                "/issuer/metadata",
                "/issuer/credentials",
                "/issuer/requests/{requestId}",
                "/issuer/status/{listId}",
                "/.well-known/did.json");

        assertEquals(expectedPaths, fieldNames(paths));
        assertTrue(openApi.path("components").path("securitySchemes").has("bearerAuth"));

        for (String protectedPath : Set.of("/issuer/metadata", "/issuer/credentials", "/issuer/requests/{requestId}")) {
            paths.path(protectedPath).fields().forEachRemaining(entry -> {
                JsonNode operation = entry.getValue();
                assertFalse(operation.path("summary").asText().isBlank(), "Missing summary for " + protectedPath);
                assertFalse(operation.path("description").asText().isBlank(), "Missing description for " + protectedPath);
                assertTrue(hasSecurityScheme(operation, "bearerAuth"),
                        "Expected bearerAuth security requirement on " + protectedPath);
            });
        }

        for (String publicPath : Set.of("/issuer/status/{listId}", "/.well-known/did.json")) {
            paths.path(publicPath).fields().forEachRemaining(entry -> {
                JsonNode operation = entry.getValue();
                assertFalse(operation.path("summary").asText().isBlank(), "Missing summary for " + publicPath);
                assertFalse(operation.path("description").asText().isBlank(), "Missing description for " + publicPath);
                assertTrue(operation.path("security").isMissingNode() || operation.path("security").isEmpty(),
                        "Public endpoint must not require authentication: " + publicPath);
            });
        }
        assertAllTagsHaveDescriptions(openApi);
    }

    private JsonNode readOpenApi(final String endpoint) throws Exception {
        String json = mockMvc.perform(get(endpoint))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(json);
    }

    private static Set<String> fieldNames(final JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return Set.copyOf(names);
    }

    private static boolean hasSecurityScheme(final JsonNode operation, final String schemeName) {
        JsonNode security = operation.path("security");
        if (!security.isArray()) {
            return false;
        }
        for (JsonNode requirement : security) {
            if (requirement.has(schemeName)) {
                return true;
            }
        }
        return false;
    }

    private static void assertAllTagsHaveDescriptions(final JsonNode openApi) {
        JsonNode tags = openApi.path("tags");
        assertFalse(tags.isEmpty(), "OpenAPI document should declare tags");
        for (JsonNode tag : tags) {
            assertFalse(tag.path("description").asText().isBlank(),
                    "Tag is missing description: " + tag.path("name").asText());
        }
    }
}
