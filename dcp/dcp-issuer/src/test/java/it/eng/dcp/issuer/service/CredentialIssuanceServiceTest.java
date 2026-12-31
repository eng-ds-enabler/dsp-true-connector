package it.eng.dcp.issuer.service;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.SignedJWT;
import it.eng.dcp.common.model.CredentialMessage;
import it.eng.dcp.common.model.CredentialRequest;
import it.eng.dcp.common.model.CredentialStatus;
import it.eng.dcp.common.model.ProfileId;
import it.eng.dcp.issuer.config.IssuerProperties;
import it.eng.dcp.issuer.model.ClaimRule;
import it.eng.dcp.issuer.model.CredentialDefinition;
import it.eng.dcp.issuer.model.CredentialDefinitionStatus;
import it.eng.dcp.issuer.model.IssuedCredential;
import it.eng.dcp.issuer.repository.CredentialDefinitionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link CredentialIssuanceService}.
 */
@ExtendWith(MockitoExtension.class)
class CredentialIssuanceServiceTest {

    private static final String PARTICIPANT_ID = "default";
    private static final String ISSUER_DID = "did:web:issuer.example.com";
    private static final String HOLDER_DID = "did:web:holder.example.com";

    @Mock
    private IssuerProperties issuerProperties;

    @Mock
    private IssuerIdentity issuerIdentity;

    @Mock
    private StatusListService statusListService;

    @Mock
    private CredentialDefinitionRepository credentialDefinitionRepository;

    private CredentialIssuanceService issuanceService;

    @BeforeEach
    void setUp() throws JOSEException {
        ECKey testSigningKey = new ECKeyGenerator(Curve.P_256).keyID("test-key-1").generate();
        lenient().when(issuerProperties.getConnectorDid()).thenReturn(ISSUER_DID);
        lenient().when(issuerIdentity.signingKey()).thenReturn(testSigningKey);
        lenient().when(issuerIdentity.did()).thenReturn(ISSUER_DID);
        lenient().when(issuerIdentity.participantContextId()).thenReturn(PARTICIPANT_ID);

        issuanceService = new CredentialIssuanceService(
                issuerProperties, issuerIdentity, statusListService, credentialDefinitionRepository);
    }

    private static CredentialDefinition activeMembershipDefinition(String id, ProfileId profile) {
        return CredentialDefinition.Builder.newInstance()
                .id(id)
                .participantContextId(PARTICIPANT_ID)
                .credentialType("MembershipCredential")
                .credentialSchema("https://example.org/schemas/membership.json")
                .offerReason("issuance")
                .profile(profile.getSpecAlias())
                .status(CredentialDefinitionStatus.ACTIVE)
                .defaultClaims(Map.of("status", "Active"))
                .claimRules(List.of(
                        new ClaimRule("membership", true, true, List.of("INTERNAL", "EXTERNAL", "OWNER"), null)))
                .build();
    }

    private static CredentialRequest requestFor(List<String> credentialIds) {
        return CredentialRequest.Builder.newInstance()
                .participantContextId(PARTICIPANT_ID)
                .issuerPid("issuer-pid-123")
                .holderPid("holder-pid-456")
                .holderDid(HOLDER_DID)
                .credentialIds(credentialIds)
                .status(CredentialStatus.RECEIVED)
                .createdAt(Instant.now())
                .build();
    }

    @Test
    @DisplayName("generateCredentialBatch() signs VC 2.0 credential and builds IssuedCredential ledger entry")
    void generateCredentialBatch_vc20_returnsContainerAndLedgerEntry() throws Exception {
        String defId = "urn:uuid:membership-vc20";
        CredentialDefinition definition = activeMembershipDefinition(defId, ProfileId.VC20_BSSL_JWT);
        when(credentialDefinitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, defId))
                .thenReturn(Optional.of(definition));
        when(statusListService.allocateStatusEntry(
                PARTICIPANT_ID, ISSUER_DID, StatusListService.REVOCATION_PURPOSE, ProfileId.VC20_BSSL_JWT))
                .thenReturn(new StatusListService.StatusListEntry("http://issuer:8084/issuer/status/list-abc", 5));

        CredentialIssuanceService.GeneratedCredentialBatch batch = issuanceService.generateCredentialBatch(
                requestFor(List.of(defId)), Map.of("membership", "INTERNAL"), null);

        assertEquals(1, batch.containers().size());
        assertEquals(1, batch.issuedCredentials().size());

        CredentialMessage.CredentialContainer container = batch.containers().get(0);
        assertEquals("MembershipCredential", container.getCredentialType());
        assertEquals("jwt", container.getFormat());

        SignedJWT jwt = SignedJWT.parse((String) container.getPayload());
        @SuppressWarnings("unchecked")
        Map<String, Object> subject = (Map<String, Object>) jwt.getJWTClaimsSet().getClaim("credentialSubject");
        assertEquals(HOLDER_DID, subject.get("id"));
        assertEquals("INTERNAL", subject.get("membership"));
        assertEquals("Active", subject.get("status"));

        IssuedCredential record = batch.issuedCredentials().get(0);
        assertEquals(PARTICIPANT_ID, record.getParticipantContextId());
        assertEquals(defId, record.getCredentialDefinitionId());
        assertEquals("MembershipCredential", record.getCredentialType());
        assertEquals("issuer-pid-123", record.getRequestId());
        assertEquals(HOLDER_DID, record.getHolderDid());
        assertEquals("vc20-bssl/jwt", record.getProfile());
        assertEquals("list-abc", record.getStatusListId());
        assertEquals(5, record.getStatusListIndex());
        assertEquals("INTERNAL", record.getIssuedClaims().get("membership"));
    }

    @Test
    @DisplayName("generateCredentialBatch() signs VC 1.1 credential with nested vc.credentialSubject")
    void generateCredentialBatch_vc11_signsNestedVc() throws Exception {
        String defId = "urn:uuid:membership-vc11";
        CredentialDefinition definition = activeMembershipDefinition(defId, ProfileId.VC11_SL2021_JWT);
        when(credentialDefinitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, defId))
                .thenReturn(Optional.of(definition));
        when(statusListService.allocateStatusEntry(
                PARTICIPANT_ID, ISSUER_DID, StatusListService.REVOCATION_PURPOSE, ProfileId.VC11_SL2021_JWT))
                .thenReturn(new StatusListService.StatusListEntry("http://issuer:8084/issuer/status/list-v11", 2));

        CredentialIssuanceService.GeneratedCredentialBatch batch = issuanceService.generateCredentialBatch(
                requestFor(List.of(defId)), Map.of("membership", "OWNER"), null);

        SignedJWT jwt = SignedJWT.parse((String) batch.containers().get(0).getPayload());
        @SuppressWarnings("unchecked")
        Map<String, Object> vc = (Map<String, Object>) jwt.getJWTClaimsSet().getClaim("vc");
        @SuppressWarnings("unchecked")
        Map<String, Object> subject = (Map<String, Object>) vc.get("credentialSubject");
        assertNotNull(subject);
        assertEquals(HOLDER_DID, subject.get("id"));
        assertEquals("OWNER", subject.get("membership"));
        assertEquals("list-v11", batch.issuedCredentials().get(0).getStatusListId());
        assertEquals(2, batch.issuedCredentials().get(0).getStatusListIndex());
    }

    @Test
    @DisplayName("generateCredentialBatch() rejects DRAFT or REVOKED definitions without allocating status entries")
    void generateCredentialBatch_inactiveDefinition_throws() {
        String draftId = "urn:uuid:draft-1";
        CredentialDefinition draft = CredentialDefinition.Builder.newInstance()
                .id(draftId)
                .participantContextId(PARTICIPANT_ID)
                .credentialType("MembershipCredential")
                .credentialSchema("https://example.org/schemas/membership.json")
                .offerReason("issuance")
                .profile(ProfileId.VC20_BSSL_JWT.getSpecAlias())
                .status(CredentialDefinitionStatus.DRAFT)
                .build();
        when(credentialDefinitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, draftId))
                .thenReturn(Optional.of(draft));

        assertThrows(IllegalArgumentException.class,
                () -> issuanceService.generateCredentialBatch(requestFor(List.of(draftId)), Map.of(), null));
        verifyNoInteractions(statusListService);
    }

    @Test
    @DisplayName("generateCredentialBatch() rejects invalid customClaims before allocating status entries")
    void generateCredentialBatch_invalidCustomClaims_throwsBeforeAllocation() {
        String defId = "urn:uuid:membership-1";
        when(credentialDefinitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, defId))
                .thenReturn(Optional.of(activeMembershipDefinition(defId, ProfileId.VC20_BSSL_JWT)));

        assertThrows(IllegalArgumentException.class,
                () -> issuanceService.generateCredentialBatch(
                        requestFor(List.of(defId)), Map.of("membership", "INVALID"), null));
        verifyNoInteractions(statusListService);
    }

    @Test
    @DisplayName("generateCredentialBatch() rejects unknown credential definition ID")
    void generateCredentialBatch_unknownDefinition_throws() {
        when(credentialDefinitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, "unknown"))
                .thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class,
                () -> issuanceService.generateCredentialBatch(requestFor(List.of("unknown")), Map.of(), null));
        verifyNoInteractions(statusListService);
    }

    @Test
    @DisplayName("generateCredentialBatch() throws CredentialIssuanceException when status allocation fails")
    void generateCredentialBatch_allocationFailure_throwsCredentialIssuanceException() {
        String defId = "urn:uuid:membership-1";
        when(credentialDefinitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, defId))
                .thenReturn(Optional.of(activeMembershipDefinition(defId, ProfileId.VC20_BSSL_JWT)));
        when(statusListService.allocateStatusEntry(eq(PARTICIPANT_ID), eq(ISSUER_DID), any(), any()))
                .thenThrow(new IllegalStateException("Contended status list"));

        CredentialIssuanceException ex = assertThrows(CredentialIssuanceException.class,
                () -> issuanceService.generateCredentialBatch(
                        requestFor(List.of(defId)), Map.of("membership", "INTERNAL"), null));
        assertEquals(List.of(defId), ex.getFailedCredentialIds());
        verify(statusListService).allocateStatusEntry(eq(PARTICIPANT_ID), eq(ISSUER_DID), any(), any());
    }
}
