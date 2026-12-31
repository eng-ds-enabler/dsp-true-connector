package it.eng.dcp.holder.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import it.eng.dcp.common.model.CredentialStatus;
import it.eng.dcp.common.model.IssuerMetadata;
import it.eng.dcp.common.model.KeyMetadata;
import it.eng.dcp.common.model.ProfileId;
import it.eng.dcp.common.participant.ParticipantContext;
import it.eng.dcp.common.participant.ParticipantState;
import it.eng.dcp.common.participant.ParticipantKeyProvider;
import it.eng.dcp.common.participant.SigningKeyReference;
import it.eng.dcp.common.service.IssuerTrustService;
import it.eng.dcp.common.service.KeyMetadataService;
import it.eng.dcp.holder.model.CredentialStatusRecord;
import it.eng.dcp.holder.model.VerifiableCredential;
import it.eng.dcp.holder.repository.CredentialStatusRepository;
import it.eng.dcp.holder.repository.VerifiableCredentialRepository;
import it.eng.dcp.holder.rest.dto.CreateCredentialRequestPayload;
import it.eng.dcp.holder.rest.dto.CredentialRequestStatusResponse;
import it.eng.dcp.holder.rest.dto.HolderCredentialDetailResponse;
import it.eng.dcp.holder.rest.dto.HolderCredentialResponse;
import it.eng.dcp.holder.rest.dto.KeyRotationResponse;
import it.eng.dcp.holder.rest.dto.SigningKeyResponse;
import it.eng.dcp.holder.rest.dto.TrustedIssuerResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HolderAdminServiceTest {

    @Mock
    private IssuerTrustService issuerTrustService;

    @Mock
    private CredentialIssuanceClient credentialIssuanceClient;

    @Mock
    private CredentialStatusRepository credentialStatusRepository;

    @Mock
    private VerifiableCredentialRepository verifiableCredentialRepository;

    @Mock
    private RevocationService revocationService;

    @Mock
    private KeyMetadataService keyMetadataService;

    @Mock
    private ParticipantKeyProvider participantKeyProvider;

    private ObjectMapper objectMapper;
    private ParticipantContext participant;
    private HolderAdminService service;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        participant = new ParticipantContext(
                "tenant-a",
                "did:web:connector.example.com:tenant-a",
                new SigningKeyReference("tenant-a-key", "tenant-a-key"),
                List.of(),
                Map.of(),
                null,
                ParticipantState.ENABLED);
        service = new HolderAdminService(
                issuerTrustService,
                credentialIssuanceClient,
                credentialStatusRepository,
                verifiableCredentialRepository,
                revocationService,
                keyMetadataService,
                participantKeyProvider,
                objectMapper,
                Duration.ofHours(24));
    }

    @Test
    @DisplayName("listTrustedIssuers combines trusted issuers with default issuer flag")
    void listTrustedIssuers_marksDefaultIssuerAndGroupsCredentialTypes() {
        when(issuerTrustService.getAllTrustedIssuers()).thenReturn(Map.of(
                "MembershipCredential", Set.of("did:web:issuer-a.example.com", "did:web:issuer-b.example.com"),
                "DataProcessorCredential", Set.of("did:web:issuer-a.example.com")));
        when(credentialIssuanceClient.getDefaultIssuerDid()).thenReturn(Optional.of("did:web:issuer-a.example.com"));

        List<TrustedIssuerResponse> result = service.listTrustedIssuers();

        assertEquals(2, result.size());
        TrustedIssuerResponse first = result.get(0);
        assertEquals("did:web:issuer-a.example.com", first.issuerDid());
        assertTrue(first.isDefault());
        assertEquals(List.of("DataProcessorCredential", "MembershipCredential"), first.credentialTypes());

        TrustedIssuerResponse second = result.get(1);
        assertEquals("did:web:issuer-b.example.com", second.issuerDid());
        assertFalse(second.isDefault());
        assertEquals(List.of("MembershipCredential"), second.credentialTypes());
    }

    @Test
    @DisplayName("getIssuerMetadata validates target issuer DID and delegates to issuance client")
    void getIssuerMetadata_validatesAndDelegates() {
        IssuerMetadata metadata = IssuerMetadata.Builder.newInstance()
                .issuer("did:web:issuer-a.example.com")
                .build();
        when(credentialIssuanceClient.resolveTargetIssuerDid("did:web:issuer-a.example.com"))
                .thenReturn("did:web:issuer-a.example.com");
        when(credentialIssuanceClient.getIssuerMetadataOf("did:web:issuer-a.example.com", participant))
                .thenReturn(metadata);

        IssuerMetadata result = service.getIssuerMetadata("did:web:issuer-a.example.com", participant);

        assertEquals("did:web:issuer-a.example.com", result.getIssuer());
        verify(credentialIssuanceClient).resolveTargetIssuerDid("did:web:issuer-a.example.com");
        verify(credentialIssuanceClient).getIssuerMetadataOf("did:web:issuer-a.example.com", participant);
    }

    @Test
    @DisplayName("requestCredentials delegates to submitCredentialRequest and maps response")
    void requestCredentials_delegatesAndMaps() {
        CredentialStatusRecord saved = CredentialStatusRecord.Builder.newInstance()
                .id("rec-1")
                .participantContextId(participant.id())
                .requestId("req-1")
                .holderPid("holder-pid-1")
                .issuerDid("did:web:issuer-a.example.com")
                .credentialIds(List.of("cred-1"))
                .statusUrl("https://issuer-a.example.com/requests/req-1")
                .status(CredentialStatus.PENDING)
                .statusDescription("Awaiting issuer approval")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
        when(credentialIssuanceClient.submitCredentialRequest(
                List.of("cred-1"), "did:web:issuer-a.example.com", participant))
                .thenReturn(saved);

        CredentialRequestStatusResponse response = service.requestCredentials(
                new CreateCredentialRequestPayload(List.of("cred-1"), "did:web:issuer-a.example.com"),
                participant);

        assertEquals("rec-1", response.id());
        assertEquals("req-1", response.requestId());
        assertEquals(CredentialStatus.PENDING, response.status());
        assertEquals("Awaiting issuer approval", response.statusDescription());
    }

    @Test
    @DisplayName("requestCredentials rejects empty credentialIds")
    void requestCredentials_rejectsEmptyCredentialIds() {
        assertThrows(IllegalArgumentException.class,
                () -> service.requestCredentials(new CreateCredentialRequestPayload(List.of(), null), participant));
    }

    @Test
    @DisplayName("listRequests and getRequest enforce participant scoping")
    void listAndGetRequests_enforceParticipantScoping() {
        CredentialStatusRecord rec = CredentialStatusRecord.Builder.newInstance()
                .id("rec-1")
                .participantContextId(participant.id())
                .requestId("req-1")
                .status(CredentialStatus.PENDING)
                .build();
        when(credentialStatusRepository.findByParticipantContextIdOrderByCreatedAtDesc(participant.id()))
                .thenReturn(List.of(rec));
        when(credentialStatusRepository.findByParticipantContextIdAndStatusOrderByCreatedAtDesc(
                participant.id(), CredentialStatus.PENDING))
                .thenReturn(List.of(rec));
        when(credentialStatusRepository.findByParticipantContextIdAndId(participant.id(), "other-tenant-rec"))
                .thenReturn(Optional.empty());

        assertEquals(1, service.listRequests(null, participant).size());
        assertEquals(1, service.listRequests(CredentialStatus.PENDING, participant).size());
        assertTrue(service.getRequest("other-tenant-rec", participant).isEmpty());
    }

    @Test
    @DisplayName("refreshRequestStatus polls status URL and updates persisted record")
    void refreshRequestStatus_pollsIssuerAndUpdatesRecord() {
        Instant createdAt = Instant.now().minusSeconds(60);
        CredentialStatusRecord existing = CredentialStatusRecord.Builder.newInstance()
                .id("rec-1")
                .participantContextId(participant.id())
                .requestId("req-1")
                .holderPid("holder-pid-1")
                .issuerDid("did:web:issuer-a.example.com")
                .credentialIds(List.of("cred-1"))
                .statusUrl("https://issuer-a.example.com/requests/req-1")
                .status(CredentialStatus.PENDING)
                .statusDescription("Awaiting issuer approval")
                .createdAt(createdAt)
                .build();
        when(credentialStatusRepository.findByParticipantContextIdAndId(participant.id(), "rec-1"))
                .thenReturn(Optional.of(existing));
        when(credentialIssuanceClient.getRequestStatus(
                "https://issuer-a.example.com/requests/req-1", "did:web:issuer-a.example.com", participant))
                .thenReturn(ResponseEntity.ok("{\"status\":\"REJECTED\",\"rejectionReason\":\"Not eligible\"}"));
        when(credentialStatusRepository.save(any(CredentialStatusRecord.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        Optional<CredentialRequestStatusResponse> refreshed = service.refreshRequestStatus("rec-1", participant);

        assertTrue(refreshed.isPresent());
        assertEquals(CredentialStatus.REJECTED, refreshed.get().status());
        assertEquals("Not eligible", refreshed.get().rejectionReason());
        assertEquals("Not eligible", refreshed.get().statusDescription());

        ArgumentCaptor<CredentialStatusRecord> captor = ArgumentCaptor.forClass(CredentialStatusRecord.class);
        verify(credentialStatusRepository).save(captor.capture());
        assertEquals("rec-1", captor.getValue().getId());
        assertEquals(createdAt, captor.getValue().getCreatedAt());
    }

    @Test
    @DisplayName("listCredentials and getCredentialDetail decode claims and degrade gracefully when revocation fails")
    void listAndGetCredentials_decodeClaimsAndHandleRevocationFailure() {
        ObjectNode subject = objectMapper.createObjectNode();
        subject.put("id", participant.did());
        subject.put("membershipLevel", "Gold");
        ObjectNode vcNode = objectMapper.createObjectNode();
        vcNode.set("credentialSubject", subject);

        ObjectNode credStatus = objectMapper.createObjectNode();
        credStatus.put("type", "StatusList2021Entry");

        VerifiableCredential vc = VerifiableCredential.Builder.newInstance()
                .id("vc-1")
                .participantContextId(participant.id())
                .holderDid(participant.did())
                .issuerDid("did:web:issuer-a.example.com")
                .credentialType("MembershipCredential")
                .profileId(ProfileId.VC11_SL2021_JWT)
                .issuanceDate(Instant.now().minusSeconds(3600))
                .expirationDate(Instant.now().plusSeconds(3600))
                .credential(vcNode)
                .credentialStatus(credStatus)
                .build();

        when(verifiableCredentialRepository.findByParticipantContextIdOrderByIssuanceDateDesc(participant.id()))
                .thenReturn(List.of(vc));
        when(verifiableCredentialRepository.findByParticipantContextIdAndId(participant.id(), "vc-1"))
                .thenReturn(Optional.of(vc));
        when(revocationService.isRevoked(vc)).thenThrow(new RuntimeException("Issuer unreachable"));

        List<HolderCredentialResponse> list = service.listCredentials(null, true, participant);
        assertEquals(1, list.size());
        assertFalse(list.get(0).expired());
        assertNull(list.get(0).revoked());
        assertEquals("UNAVAILABLE", list.get(0).revocationCheckStatus());

        Optional<HolderCredentialDetailResponse> detail = service.getCredentialDetail("vc-1", true, participant);
        assertTrue(detail.isPresent());
        assertEquals("Gold", detail.get().claims().get("membershipLevel"));
        assertNotNull(detail.get().credentialStatus());
        assertEquals("UNAVAILABLE", detail.get().revocationCheckStatus());
    }

    @Test
    @DisplayName("listSigningKeys computes withinGracePeriod against configured grace duration")
    void listSigningKeys_computesGracePeriod() {
        Instant now = Instant.now();
        KeyMetadata activeKey = KeyMetadata.Builder.newInstance()
                .id("k-1")
                .participantContextId(participant.id())
                .alias("tenant-a-key-2")
                .active(true)
                .archived(false)
                .createdAt(now.minusSeconds(60))
                .build();
        KeyMetadata recentArchived = KeyMetadata.Builder.newInstance()
                .id("k-2")
                .participantContextId(participant.id())
                .alias("tenant-a-key-1")
                .active(false)
                .archived(true)
                .createdAt(now.minusSeconds(7200))
                .archivedAt(now.minusSeconds(3600))
                .build();
        KeyMetadata oldArchived = KeyMetadata.Builder.newInstance()
                .id("k-3")
                .participantContextId(participant.id())
                .alias("tenant-a-key-0")
                .active(false)
                .archived(true)
                .createdAt(now.minus(Duration.ofDays(10)))
                .archivedAt(now.minus(Duration.ofDays(5)))
                .build();

        when(keyMetadataService.listKeys(participant.id()))
                .thenReturn(List.of(activeKey, recentArchived, oldArchived));

        List<SigningKeyResponse> keys = service.listSigningKeys(participant);

        assertEquals(3, keys.size());
        assertTrue(keys.get(0).withinGracePeriod());
        assertTrue(keys.get(1).withinGracePeriod());
        assertFalse(keys.get(2).withinGracePeriod());
    }

    @Test
    @DisplayName("rotateSigningKey delegates to ParticipantKeyProvider and returns KeyRotationResponse")
    void rotateSigningKey_delegatesToProvider() {
        when(participantKeyProvider.rotate(eq(participant))).thenReturn("tenant-a-key-new");

        KeyRotationResponse response = service.rotateSigningKey(participant);

        assertEquals("tenant-a-key-new", response.newAlias());
        assertNotNull(response.rotatedAt());
        assertNotNull(response.message());
        verify(participantKeyProvider).rotate(participant);
    }
}
