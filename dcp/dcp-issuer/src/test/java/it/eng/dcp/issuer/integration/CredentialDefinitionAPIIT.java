package it.eng.dcp.issuer.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import it.eng.dcp.common.config.BaseDidDocumentConfiguration;
import it.eng.dcp.common.exception.DidResolutionException;
import it.eng.dcp.common.model.CredentialMessage;
import it.eng.dcp.common.model.DidDocument;
import it.eng.dcp.common.service.did.DidResolverService;
import it.eng.dcp.common.service.did.ResolvedVerificationMethod;
import it.eng.dcp.issuer.service.CredentialDeliveryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;

import java.io.IOException;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end integration tests for Verifiable Credential Definition CRUD, lifecycle guards,
 * hybrid claim validation, and batch cascade revocation against real Testcontainers MongoDB.
 */
class CredentialDefinitionAPIIT extends BaseIssuerIntegrationTest {

    private static final String HOLDER_DID = "did:test:holder";
    private static final String HOLDER_KEY_ID = "holder-key-1";

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private BaseDidDocumentConfiguration didConfig;

    @MockitoBean
    private DidResolverService didResolverService;

    @MockitoBean
    private CredentialDeliveryService credentialDeliveryService;

    @Override
    @BeforeEach
    void beforeEach() throws JOSEException {
        super.beforeEach();
        reset(credentialDeliveryService);
        when(credentialDeliveryService.deliverCredentials(anyString(), anyList())).thenReturn(true);
        when(credentialDeliveryService.rejectCredentialRequest(anyString(), anyString())).thenReturn(true);
        try {
            when(didResolverService.fetchDidDocumentCached(anyString()))
                    .thenAnswer(inv -> DidDocument.Builder.newInstance().id(inv.getArgument(0)).build());
            when(didResolverService.resolveVerificationMethod(eq(HOLDER_DID), anyString(), any()))
                    .thenReturn(Optional.of(new ResolvedVerificationMethod(
                            HOLDER_DID + "#" + HOLDER_KEY_ID, holderKeyPair.toPublicJWK())));
        } catch (IOException | DidResolutionException ex) {
            throw new IllegalStateException("Failed to stub DID resolver", ex);
        }
    }

    @Test
    @DisplayName("Startup bootstrap seeds initial active credentials into MongoDB")
    void startupBootstrap_seedsInitialActiveCredentials() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/issuer/credentials")
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode array = objectMapper.readTree(result.getResponse().getContentAsString());
        assertTrue(array.isArray() && array.size() >= 3, "Expected at least 3 seeded definitions");
        boolean hasSeededMembership = false;
        for (JsonNode item : array) {
            if ("urn:uuid:550e8400-e29b-41d4-a716-446655440000".equals(item.path("id").asText())) {
                hasSeededMembership = true;
                assertEquals("ACTIVE", item.path("status").asText());
            }
        }
        assertTrue(hasSeededMembership, "Expected seeded MembershipCredential in MongoDB");
    }

    @Test
    @DisplayName("Unauthenticated and non-admin requests to /api/issuer/credentials/** are rejected")
    void security_unauthenticatedAndNonAdminRejected() throws Exception {
        mockMvc.perform(get("/api/issuer/credentials"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/issuer/credentials/options"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/issuer/credentials")
                        .with(httpBasic(NON_ADMIN_USERNAME, NON_ADMIN_PASSWORD)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Unused DRAFT definition can be created, updated, and hard-deleted with 204")
    void draftLifecycle_createUpdateHardDelete() throws Exception {
        String draftId = "urn:uuid:" + UUID.randomUUID();
        Map<String, Object> createBody = Map.of(
                "id", draftId,
                "credentialType", "CountryOfOriginCredential",
                "credentialSchema", "https://example.org/schemas/country.json",
                "offerReason", "issuance",
                "bindingMethods", List.of("did:web"),
                "profile", "vc20-bssl/jwt",
                "defaultClaims", Map.of(),
                "claimRules", List.of(Map.of(
                        "name", "countryOfOrigin",
                        "required", true,
                        "overridable", true,
                        "allowedValues", List.of(),
                        "pattern", "^[A-Z]{2}$")));

        mockMvc.perform(post("/api/issuer/credentials")
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createBody)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(draftId))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.editable").value(true))
                .andExpect(jsonPath("$.deleteAction").value("HARD_DELETE"));

        // Verify DRAFT is hidden from both protocol and admin /metadata
        assertFalse(metadataContainsCredentialId(getProtocolMetadata(), draftId));
        assertFalse(metadataContainsCredentialId(getAdminMetadata(), draftId));

        // Update while DRAFT and unissued succeeds
        Map<String, Object> updateBody = Map.of(
                "credentialType", "CountryOfOriginCredential",
                "credentialSchema", "https://example.org/schemas/country-v2.json",
                "offerReason", "reissue",
                "bindingMethods", List.of("did:web", "did:key"),
                "profile", "vc20-bssl/jwt",
                "defaultClaims", Map.of(),
                "claimRules", List.of(Map.of(
                        "name", "countryOfOrigin",
                        "required", true,
                        "overridable", true,
                        "allowedValues", List.of(),
                        "pattern", "^[A-Z]{2}$")));

        mockMvc.perform(put("/api/issuer/credentials/{id}", draftId)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offerReason").value("reissue"));

        // Hard-delete returns 204 and removes from MongoDB
        mockMvc.perform(delete("/api/issuer/credentials/{id}", draftId)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/issuer/credentials/{id}", draftId)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Full lifecycle: create DRAFT -> activate -> hybrid claim approval -> edit guard -> cascade revoke")
    void fullLifecycle_activateIssueHybridClaimsAndCascadeRevoke() throws Exception {
        String defId = "urn:uuid:" + UUID.randomUUID();
        Map<String, Object> createBody = Map.of(
                "id", defId,
                "credentialType", "MembershipCredential",
                "credentialSchema", "https://example.org/schemas/membership-hybrid.json",
                "offerReason", "issuance",
                "bindingMethods", List.of("did:web"),
                "profile", "vc20-bssl/jwt",
                "defaultClaims", Map.of("issuerScope", "dataspace-a"),
                "claimRules", List.of(Map.of(
                        "name", "membership",
                        "required", true,
                        "overridable", true,
                        "allowedValues", List.of("INTERNAL", "EXTERNAL", "OWNER"))));

        // 1. Create DRAFT
        mockMvc.perform(post("/api/issuer/credentials")
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createBody)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"));

        // 2. Activate -> appears in GET /issuer/metadata, PUT now returns 409
        mockMvc.perform(post("/api/issuer/credentials/{id}/activate", defId)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.editable").value(false));

        assertTrue(metadataContainsCredentialId(getProtocolMetadata(), defId));

        Map<String, Object> updateBody = Map.of(
                "credentialType", "MembershipCredential",
                "credentialSchema", "https://example.org/schemas/changed.json",
                "offerReason", "issuance",
                "bindingMethods", List.of("did:web"),
                "profile", "vc20-bssl/jwt",
                "defaultClaims", Map.of(),
                "claimRules", List.of());

        mockMvc.perform(put("/api/issuer/credentials/{id}", defId)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateBody)))
                .andExpect(status().isConflict());

        // 3. Holder submits POST /issuer/credentials for the new definition ID
        Map<String, Object> requestPayload = Map.of(
                "@context", List.of("https://w3id.org/dspace-dcp/v1.0/dcp.jsonld"),
                "type", "CredentialRequestMessage",
                "holderPid", "holder-pid-" + UUID.randomUUID(),
                "credentials", List.of(Map.of("id", defId)));

        MvcResult reqResult = mockMvc.perform(post("/issuer/credentials")
                        .header("Authorization", "Bearer " + createHolderToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(requestPayload)))
                .andExpect(status().isCreated())
                .andReturn();

        String location = reqResult.getResponse().getHeader("Location");
        assertNotNull(location);
        String requestId = location.substring(location.lastIndexOf('/') + 1);

        // 4. Approve with INVALID membership value -> 400 Bad Request
        mockMvc.perform(post("/api/issuer/requests/{requestId}/approve", requestId)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("customClaims", Map.of("membership", "INVALID")))))
                .andExpect(status().isBadRequest());

        // 5. Approve with valid membership=INTERNAL -> 200 OK & signed JWT has custom claim + holderDid
        mockMvc.perform(post("/api/issuer/requests/{requestId}/approve", requestId)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("customClaims", Map.of("membership", "INTERNAL")))))
                .andExpect(status().isOk());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<CredentialMessage.CredentialContainer>> containersCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(credentialDeliveryService).deliverCredentials(eq(requestId), containersCaptor.capture());
        List<CredentialMessage.CredentialContainer> delivered = containersCaptor.getValue();
        assertEquals(1, delivered.size());

        SignedJWT signedJwt = SignedJWT.parse((String) delivered.get(0).getPayload());
        @SuppressWarnings("unchecked")
        Map<String, Object> subject = (Map<String, Object>) signedJwt.getJWTClaimsSet().getClaim("credentialSubject");
        assertNotNull(subject);
        assertEquals(HOLDER_DID, subject.get("id"));
        assertEquals("INTERNAL", subject.get("membership"));
        assertEquals("dataspace-a", subject.get("issuerScope"));

        // 6. Verify /issued lists the record with statusListId and statusListIndex
        MvcResult issuedResult = mockMvc.perform(get("/api/issuer/credentials/{id}/issued", defId)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode issuedList = objectMapper.readTree(issuedResult.getResponse().getContentAsString());
        assertEquals(1, issuedList.size());
        String statusListId = issuedList.get(0).path("statusListId").asText();
        int statusListIndex = issuedList.get(0).path("statusListIndex").asInt();
        assertFalse(statusListId.isBlank());
        assertFalse(issuedList.get(0).path("revoked").asBoolean());

        // 7. Deactivate back to DRAFT -> PUT is STILL blocked with 409 because issuedCount > 0
        mockMvc.perform(post("/api/issuer/credentials/{id}/deactivate", defId)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.editable").value(false))
                .andExpect(jsonPath("$.deleteAction").value("CASCADE_REVOKE"));

        mockMvc.perform(put("/api/issuer/credentials/{id}", defId)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateBody)))
                .andExpect(status().isConflict());

        // 8. Re-activate then DELETE -> cascade-revokes issued credential, sets bit in StatusList, marks REVOKED
        mockMvc.perform(post("/api/issuer/credentials/{id}/activate", defId)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD)))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/issuer/credentials/{id}", defId)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action").value("REVOKED"))
                .andExpect(jsonPath("$.revokedCount").value(1));

        // Hidden from /issuer/metadata and marked REVOKED
        assertFalse(metadataContainsCredentialId(getProtocolMetadata(), defId));
        mockMvc.perform(get("/api/issuer/credentials/{id}", defId)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVOKED"))
                .andExpect(jsonPath("$.activeIssuedCount").value(0))
                .andExpect(jsonPath("$.revokedIssuedCount").value(1));

        // Verify the status list now marks statusListIndex as revoked
        MvcResult listResult = mockMvc.perform(get("/api/issuer/status-lists/{listId}", statusListId)
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode statusListJson = objectMapper.readTree(listResult.getResponse().getContentAsString());
        boolean indexRevoked = false;
        for (JsonNode idx : statusListJson.path("revokedIndices")) {
            if (idx.asInt() == statusListIndex) {
                indexRevoked = true;
                break;
            }
        }
        assertTrue(indexRevoked, "Expected statusListIndex " + statusListIndex + " to be revoked in status list");
    }

    private JsonNode getProtocolMetadata() throws Exception {
        MvcResult result = mockMvc.perform(get("/issuer/metadata")
                        .header("Authorization", "Bearer " + createHolderToken()))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode getAdminMetadata() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/issuer/metadata")
                        .with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private static boolean metadataContainsCredentialId(JsonNode metadata, String id) {
        for (JsonNode item : metadata.path("credentialsSupported")) {
            if (id.equals(item.path("id").asText())) {
                return true;
            }
        }
        return false;
    }

    private String createHolderToken() throws JOSEException {
        Instant now = Instant.now();
        String aud = didConfig.getDidDocumentConfig().getDid();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(HOLDER_DID)
                .subject(HOLDER_DID)
                .audience(aud)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .notBeforeTime(Date.from(now))
                .jwtID(UUID.randomUUID().toString())
                .build();
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.ES256)
                .keyID(holderKeyPair.getKeyID())
                .build();
        SignedJWT jwt = new SignedJWT(header, claims);
        jwt.sign(new ECDSASigner(holderKeyPair.toECPrivateKey()));
        return jwt.serialize();
    }
}
