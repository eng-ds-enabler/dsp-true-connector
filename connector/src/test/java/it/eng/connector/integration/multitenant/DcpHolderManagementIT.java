package it.eng.connector.integration.multitenant;

import com.fasterxml.jackson.databind.JsonNode;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import it.eng.connector.model.Role;
import it.eng.connector.model.User;
import it.eng.dcp.common.model.CredentialStatus;
import it.eng.dcp.common.participant.ParticipantContext;
import it.eng.dcp.common.repository.KeyMetadataRepository;
import it.eng.dcp.common.service.IssuerTrustService;
import it.eng.dcp.common.service.sts.SelfIssuedIdTokenService;
import it.eng.dcp.holder.model.CredentialStatusRecord;
import it.eng.dcp.holder.repository.CredentialStatusRepository;
import it.eng.dcp.holder.repository.VerifiableCredentialRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end integration tests for multi-tenant DCP Holder management APIs when DCP is enabled.
 */
@TestPropertySource(properties = {
        "dcp.participant.resolver=path",
        "application.auth.dcp.enabled=true"
})
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.port=0")
class DcpHolderManagementIT extends AbstractTenantIsolationIT {

    private static final String ISSUER_DID = "did:web:issuer.example";
    private static final String ISSUER_TOKEN = "issuer-id-token";
    private static final String ISSUER_ACCESS_TOKEN = "issuer-access-token";
    private static final String CREDENTIAL_A_ID = "urn:uuid:mgmt-tenant-a-cred";
    private static final String REQUEST_ISSUED_ID = "req-mgmt-issued-a";
    private static final String REQUEST_REJECTED_ID = "req-mgmt-rejected-a";
    private static final String HOLDER_PID_ISSUED = "holder-pid-issued-a";
    private static final String HOLDER_PID_REJECTED = "holder-pid-rejected-a";

    @MockitoBean
    private SelfIssuedIdTokenService selfIssuedIdTokenService;

    @MockitoBean
    private IssuerTrustService issuerTrustService;

    @Autowired
    private VerifiableCredentialRepository credentialRepository;

    @Autowired
    private CredentialStatusRepository credentialStatusRepository;

    @Autowired
    private KeyMetadataRepository keyMetadataRepository;

    @AfterEach
    void cleanUpDcpRecords() {
        credentialRepository.deleteById(CREDENTIAL_A_ID);
        credentialStatusRepository.findByParticipantContextIdOrderByCreatedAtDesc(TENANT_A)
                .forEach(r -> credentialStatusRepository.deleteById(r.getId()));
        credentialStatusRepository.findByParticipantContextIdOrderByCreatedAtDesc(TENANT_B)
                .forEach(r -> credentialStatusRepository.deleteById(r.getId()));
    }

    private static RequestPostProcessor superAdmin() {
        return user(new User("urn:uuid:mgmt-super-admin", "Super", "Admin",
                "super-admin@mail.com", "password", true, false, false, Role.SUPER_ADMIN, null));
    }

    @Test
    @DisplayName("GET /api/v1/dcp/status returns enabled capabilities for both ADMIN and SUPER_ADMIN")
    void statusEndpoint_accessibleToAdminAndSuperAdmin() throws Exception {
        mockMvc.perform(get("/api/v1/dcp/status").with(adminOf(TENANT_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dcpEnabled", is(true)))
                .andExpect(jsonPath("$.holderEnabled", is(true)))
                .andExpect(jsonPath("$.tenantScopedAccess", is(true)));

        mockMvc.perform(get("/api/v1/dcp/status").with(superAdmin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dcpEnabled", is(true)))
                .andExpect(jsonPath("$.holderEnabled", is(true)))
                .andExpect(jsonPath("$.tenantScopedAccess", is(true)));
    }

    @Test
    @DisplayName("SUPER_ADMIN gets 403 on tenant-scoped /api/v1/dcp/** management endpoints")
    void superAdmin_forbiddenOnHolderManagementEndpoints() throws Exception {
        mockMvc.perform(get("/api/v1/dcp/did").with(superAdmin()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/dcp/keys").with(superAdmin()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/dcp/requests").with(superAdmin()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/dcp/credentials").with(superAdmin()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Pending requests correlate in place on ISSUED/REJECTED delivery and remain tenant-isolated")
    void credentialRequestsAndWallet_correlateAndIsolateTenants() throws Exception {
        stubIssuerAuthorization();

        CredentialStatusRecord pendingIssued = credentialStatusRepository.save(
                CredentialStatusRecord.Builder.newInstance()
                        .participantContextId(TENANT_A)
                        .requestId(REQUEST_ISSUED_ID)
                        .holderPid(HOLDER_PID_ISSUED)
                        .issuerDid(ISSUER_DID)
                        .status(CredentialStatus.PENDING)
                        .credentialIds(List.of("membership-cred"))
                        .createdAt(Instant.now())
                        .updatedAt(Instant.now())
                        .build());

        CredentialStatusRecord pendingRejected = credentialStatusRepository.save(
                CredentialStatusRecord.Builder.newInstance()
                        .participantContextId(TENANT_A)
                        .requestId(REQUEST_REJECTED_ID)
                        .holderPid(HOLDER_PID_REJECTED)
                        .issuerDid(ISSUER_DID)
                        .status(CredentialStatus.PENDING)
                        .credentialIds(List.of("membership-cred"))
                        .createdAt(Instant.now())
                        .updatedAt(Instant.now())
                        .build());

        // Tenant A sees its pending requests; Tenant B sees none and gets 404 by ID
        mockMvc.perform(get("/api/v1/dcp/requests").with(adminOf(TENANT_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", is(2)));

        mockMvc.perform(get("/api/v1/dcp/requests").with(adminOf(TENANT_B)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", is(0)));

        mockMvc.perform(get("/api/v1/dcp/requests/" + pendingIssued.getId()).with(adminOf(TENANT_B)))
                .andExpect(status().isNotFound());

        // Deliver ISSUED CredentialMessage for Tenant A -> correlates in place
        mockMvc.perform(post("/" + TENANT_A + "/dcp/credentials")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ISSUER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(issuedCredentialMessage(credentialJwt(CREDENTIAL_A_ID, "did:web:holder:" + TENANT_A))))
                .andExpect(status().isOk());

        // Deliver REJECTED CredentialMessage for Tenant A -> correlates in place with rejection reason
        mockMvc.perform(post("/" + TENANT_A + "/dcp/credentials")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ISSUER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rejectedCredentialMessage()))
                .andExpect(status().isOk());

        // Still exactly 2 records for Tenant A (in-place correlation, no duplicates)
        mockMvc.perform(get("/api/v1/dcp/requests").with(adminOf(TENANT_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", is(2)));

        mockMvc.perform(get("/api/v1/dcp/requests").param("status", "REJECTED").with(adminOf(TENANT_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", is(1)))
                .andExpect(jsonPath("$[0].id", is(pendingRejected.getId())))
                .andExpect(jsonPath("$[0].status", is("REJECTED")))
                .andExpect(jsonPath("$[0].rejectionReason", is("policy denied")));

        mockMvc.perform(get("/api/v1/dcp/requests/" + pendingIssued.getId()).with(adminOf(TENANT_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(pendingIssued.getId())))
                .andExpect(jsonPath("$.status", is("ISSUED")));

        // Wallet endpoints: Tenant A lists and inspects VC; Tenant B sees empty list and gets 404
        mockMvc.perform(get("/api/v1/dcp/credentials").with(adminOf(TENANT_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", is(1)))
                .andExpect(jsonPath("$[0].id", is(CREDENTIAL_A_ID)))
                .andExpect(jsonPath("$[0].credentialType", is("MembershipCredential")));

        mockMvc.perform(get("/api/v1/dcp/credentials/" + CREDENTIAL_A_ID).with(adminOf(TENANT_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(CREDENTIAL_A_ID)))
                .andExpect(jsonPath("$.claims.membershipTier", is("gold")));

        mockMvc.perform(get("/api/v1/dcp/credentials").with(adminOf(TENANT_B)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", is(0)));

        mockMvc.perform(get("/api/v1/dcp/credentials/" + CREDENTIAL_A_ID).with(adminOf(TENANT_B)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Key rotation updates Tenant A keys and DID document without affecting Tenant B")
    void keyRotation_scopedToTenantA() throws Exception {
        MvcResult beforeDidA = mockMvc.perform(get("/api/v1/dcp/did").with(adminOf(TENANT_A)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode didAJsonBefore = jsonMapper.readTree(beforeDidA.getResponse().getContentAsString());

        MvcResult beforeDidB = mockMvc.perform(get("/api/v1/dcp/did").with(adminOf(TENANT_B)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode didBJsonBefore = jsonMapper.readTree(beforeDidB.getResponse().getContentAsString());

        MvcResult beforeKeysA = mockMvc.perform(get("/api/v1/dcp/keys").with(adminOf(TENANT_A)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode keysABefore = jsonMapper.readTree(beforeKeysA.getResponse().getContentAsString());
        String initialKeyIdA = keysABefore.isArray() && !keysABefore.isEmpty()
                ? keysABefore.get(0).path("alias").asText()
                : "";

        // Rotate Tenant A signing key
        MvcResult rotateResult = mockMvc.perform(post("/api/v1/dcp/keys/rotate").with(adminOf(TENANT_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.newAlias").isNotEmpty())
                .andReturn();
        String newKeyIdA = jsonMapper.readTree(rotateResult.getResponse().getContentAsString())
                .path("newAlias").asText();
        assertNotEquals(initialKeyIdA, newKeyIdA);

        // Tenant A keys include the new active key
        MvcResult afterKeysA = mockMvc.perform(get("/api/v1/dcp/keys").with(adminOf(TENANT_A)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode keysAAfter = jsonMapper.readTree(afterKeysA.getResponse().getContentAsString());
        assertTrue(keysAAfter.size() >= 1);
        assertTrue(afterKeysA.getResponse().getContentAsString().contains(newKeyIdA));

        // Tenant A DID document reflects the rotated key
        MvcResult afterDidA = mockMvc.perform(get("/api/v1/dcp/did").with(adminOf(TENANT_A)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode didAJsonAfter = jsonMapper.readTree(afterDidA.getResponse().getContentAsString());
        assertNotEquals(didAJsonBefore, didAJsonAfter);

        // Tenant B DID document is unchanged
        MvcResult afterDidB = mockMvc.perform(get("/api/v1/dcp/did").with(adminOf(TENANT_B)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode didBJsonAfter = jsonMapper.readTree(afterDidB.getResponse().getContentAsString());
        assertEquals(didBJsonBefore, didBJsonAfter);

        // Clean up rotated key metadata for Tenant A
        keyMetadataRepository.findByParticipantContextIdOrderByCreatedAtDesc(TENANT_A)
                .stream()
                .filter(k -> newKeyIdA.equals(k.getAlias()))
                .forEach(k -> keyMetadataRepository.deleteById(k.getId()));
    }

    private void stubIssuerAuthorization() {
        JWTClaimsSet issuerClaims = new JWTClaimsSet.Builder()
                .issuer(ISSUER_DID)
                .subject(ISSUER_DID)
                .claim("token", ISSUER_ACCESS_TOKEN)
                .build();
        when(selfIssuedIdTokenService.validateToken(eq(ISSUER_TOKEN), any(ParticipantContext.class)))
                .thenReturn(issuerClaims);
        when(selfIssuedIdTokenService.validateAccessToken(eq(ISSUER_ACCESS_TOKEN), eq(ISSUER_DID),
                any(ParticipantContext.class))).thenReturn(new JWTClaimsSet.Builder().build());
        when(issuerTrustService.isTrusted("MembershipCredential", ISSUER_DID)).thenReturn(true);
    }

    private static String issuedCredentialMessage(String credentialJwt) {
        return """
                {"@context":["https://w3id.org/dspace-dcp/v1.0/dcp.jsonld"],
                 "type":"CredentialMessage",
                 "issuerPid":"issuer-pid-issued-a",
                 "requestId":"%s",
                 "holderPid":"%s",
                 "status":"ISSUED",
                 "credentials":[{"credentialType":"MembershipCredential","format":"jwt","payload":"%s"}]}
                """.formatted(REQUEST_ISSUED_ID, HOLDER_PID_ISSUED, credentialJwt);
    }

    private static String rejectedCredentialMessage() {
        return """
                {"@context":["https://w3id.org/dspace-dcp/v1.0/dcp.jsonld"],
                 "type":"CredentialMessage",
                 "issuerPid":"issuer-pid-rejected-a",
                 "requestId":"%s",
                 "holderPid":"%s",
                 "status":"REJECTED",
                 "rejectionReason":"policy denied"}
                """.formatted(REQUEST_REJECTED_ID, HOLDER_PID_REJECTED);
    }

    private static String credentialJwt(String credentialId, String holderDid) {
        try {
            ECKey key = new ECKeyGenerator(Curve.P_256).keyID("mgmt-test-key").generate();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(ISSUER_DID)
                    .subject(holderDid)
                    .claim("vc", Map.of(
                            "id", credentialId,
                            "type", List.of("VerifiableCredential", "MembershipCredential"),
                            "credentialSubject", Map.of("id", holderDid, "membershipTier", "gold"),
                            "issuanceDate", "2024-01-01T00:00:00Z"))
                    .build();
            SignedJWT signedJwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.ES256).keyID("mgmt-test-key").build(), claims);
            signedJwt.sign(new ECDSASigner(key));
            return signedJwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException("Could not build test credential JWT", e);
        }
    }
}
