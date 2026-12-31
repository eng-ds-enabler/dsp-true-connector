package it.eng.dcp.issuer.service;

import it.eng.dcp.common.audit.DcpAuditEventType;
import it.eng.dcp.common.model.CredentialStatus;
import it.eng.dcp.common.model.ProfileId;
import it.eng.dcp.common.repository.CredentialRequestRepository;
import it.eng.dcp.common.service.audit.DcpAuditEventPublisher;
import it.eng.dcp.issuer.model.ClaimRule;
import it.eng.dcp.issuer.model.CredentialDefinition;
import it.eng.dcp.issuer.model.CredentialDefinitionStatus;
import it.eng.dcp.issuer.model.IssuedCredential;
import it.eng.dcp.issuer.repository.CredentialDefinitionRepository;
import it.eng.dcp.issuer.repository.IssuedCredentialRepository;
import jakarta.validation.ValidationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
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
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link CredentialDefinitionService}.
 */
@ExtendWith(MockitoExtension.class)
class CredentialDefinitionServiceTest {

    private static final String PARTICIPANT_ID = "default";
    private static final Set<CredentialStatus> OPEN_STATUSES =
            Set.of(CredentialStatus.PENDING, CredentialStatus.RECEIVED);

    @Mock
    private CredentialDefinitionRepository definitionRepository;

    @Mock
    private IssuedCredentialRepository issuedRepository;

    @Mock
    private CredentialRequestRepository requestRepository;

    @Mock
    private StatusListService statusListService;

    @Mock
    private DcpAuditEventPublisher auditPublisher;

    @Mock
    private IssuerIdentity issuerIdentity;

    private CredentialDefinitionService service;

    @BeforeEach
    void setUp() {
        lenient().when(issuerIdentity.participantContextId()).thenReturn(PARTICIPANT_ID);
        service = new CredentialDefinitionService(
                definitionRepository,
                issuedRepository,
                requestRepository,
                statusListService,
                auditPublisher,
                issuerIdentity);
    }

    private static CredentialDefinition definition(String id, CredentialDefinitionStatus status) {
        return CredentialDefinition.Builder.newInstance()
                .id(id)
                .participantContextId(PARTICIPANT_ID)
                .credentialType("MembershipCredential")
                .credentialSchema("https://example.org/schemas/membership.json")
                .offerReason("issuance")
                .profile(ProfileId.VC20_BSSL_JWT.getSpecAlias())
                .status(status)
                .build();
    }

    private static CredentialDefinitionService.CreateCommand validCreateCommand(String id) {
        return new CredentialDefinitionService.CreateCommand(
                id,
                "MembershipCredential",
                "https://example.org/schemas/membership.json",
                "issuance",
                List.of("did:web"),
                ProfileId.VC20_BSSL_JWT.getSpecAlias(),
                null,
                Map.of("tier", "standard"),
                List.of(new ClaimRule("membership", true, true, List.of("INTERNAL", "EXTERNAL", "OWNER"), null)));
    }

    private static CredentialDefinitionService.UpdateCommand validUpdateCommand() {
        return new CredentialDefinitionService.UpdateCommand(
                "MembershipCredential",
                "https://example.org/schemas/membership-v2.json",
                "reissue",
                List.of("did:web", "did:key"),
                ProfileId.VC11_SL2021_JWT.getSpecAlias(),
                null,
                Map.of("tier", "premium"),
                List.of());
    }

    @Test
    @DisplayName("create() creates DRAFT definition with auto-generated urn:uuid ID and publishes audit event")
    void create_omittedId_createsDraftAndAudits() {
        when(definitionRepository.existsByParticipantContextIdAndId(eq(PARTICIPANT_ID), any())).thenReturn(false);
        when(definitionRepository.save(any(CredentialDefinition.class))).thenAnswer(inv -> inv.getArgument(0));

        CredentialDefinitionService.CredentialDefinitionView view = service.create(validCreateCommand(null));

        assertNotNull(view.definition().getId());
        assertTrue(view.definition().getId().startsWith("urn:uuid:"));
        assertEquals(CredentialDefinitionStatus.DRAFT, view.definition().getStatus());
        assertTrue(view.editable());
        assertNull(view.nonEditableReason());
        assertEquals(CredentialDefinitionService.DeleteAction.HARD_DELETE, view.deleteAction());
        verify(auditPublisher).publishEvent(eq(PARTICIPANT_ID), eq(DcpAuditEventType.CREDENTIAL_DEFINITION_CREATED),
                any(), eq("issuer"), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("create() rejects duplicate ID with CredentialDefinitionConflictException")
    void create_duplicateId_throwsConflict() {
        when(definitionRepository.existsByParticipantContextIdAndId(PARTICIPANT_ID, "urn:uuid:dup-1"))
                .thenReturn(true);

        assertThrows(CredentialDefinitionConflictException.class,
                () -> service.create(validCreateCommand("urn:uuid:dup-1")));
        verify(definitionRepository, never()).save(any());
    }

    @Test
    @DisplayName("create() rejects unsupported profile with ValidationException")
    void create_unsupportedProfile_throwsValidation() {
        CredentialDefinitionService.CreateCommand bad = new CredentialDefinitionService.CreateCommand(
                "urn:uuid:bad-1", "MembershipCredential", "https://example.org/s.json", "issuance",
                List.of("did:web"), "unsupported/jwt", null, Map.of(), List.of());

        assertThrows(ValidationException.class, () -> service.create(bad));
        verify(definitionRepository, never()).save(any());
    }

    @Test
    @DisplayName("list() and get() compute issued, active, revoked, pending counts and UI guard flags")
    void listAndGet_computeCountsAndGuards() {
        CredentialDefinition active = definition("urn:uuid:c1", CredentialDefinitionStatus.ACTIVE);
        when(definitionRepository.findByParticipantContextIdAndStatusOrderByCreatedAtDesc(
                PARTICIPANT_ID, CredentialDefinitionStatus.ACTIVE)).thenReturn(List.of(active));
        when(definitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, "urn:uuid:c1"))
                .thenReturn(Optional.of(active));
        when(issuedRepository.countByParticipantContextIdAndCredentialDefinitionId(PARTICIPANT_ID, "urn:uuid:c1"))
                .thenReturn(5L);
        when(issuedRepository.countByParticipantContextIdAndCredentialDefinitionIdAndRevokedFalse(
                PARTICIPANT_ID, "urn:uuid:c1")).thenReturn(3L);
        when(requestRepository.countByParticipantContextIdAndCredentialIdsContainingAndStatusIn(
                PARTICIPANT_ID, "urn:uuid:c1", OPEN_STATUSES)).thenReturn(1L);

        List<CredentialDefinitionService.CredentialDefinitionView> list =
                service.list(Optional.of(CredentialDefinitionStatus.ACTIVE));
        CredentialDefinitionService.CredentialDefinitionView single = service.get("urn:uuid:c1");

        assertEquals(1, list.size());
        assertEquals(5L, single.issuedCount());
        assertEquals(3L, single.activeIssuedCount());
        assertEquals(2L, single.revokedIssuedCount());
        assertEquals(1L, single.pendingRequestCount());
        assertFalse(single.editable());
        assertNotNull(single.nonEditableReason());
        assertEquals(CredentialDefinitionService.DeleteAction.CASCADE_REVOKE, single.deleteAction());
    }

    @Test
    @DisplayName("update() succeeds for unissued DRAFT definition with no pending requests and audits")
    void update_unissuedDraft_succeeds() {
        CredentialDefinition draft = definition("urn:uuid:d1", CredentialDefinitionStatus.DRAFT);
        when(definitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, "urn:uuid:d1"))
                .thenReturn(Optional.of(draft));
        when(issuedRepository.countByParticipantContextIdAndCredentialDefinitionId(PARTICIPANT_ID, "urn:uuid:d1"))
                .thenReturn(0L);
        when(requestRepository.countByParticipantContextIdAndCredentialIdsContainingAndStatusIn(
                PARTICIPANT_ID, "urn:uuid:d1", OPEN_STATUSES)).thenReturn(0L);
        when(definitionRepository.save(any(CredentialDefinition.class))).thenAnswer(inv -> inv.getArgument(0));

        CredentialDefinitionService.CredentialDefinitionView updated =
                service.update("urn:uuid:d1", validUpdateCommand());

        assertEquals("reissue", updated.definition().getOfferReason());
        assertEquals(ProfileId.VC11_SL2021_JWT.getSpecAlias(), updated.definition().getProfile());
        verify(auditPublisher).publishEvent(eq(PARTICIPANT_ID), eq(DcpAuditEventType.CREDENTIAL_DEFINITION_UPDATED),
                any(), eq("issuer"), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("update() throws conflict when status is ACTIVE")
    void update_activeDefinition_throwsConflict() {
        when(definitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, "urn:uuid:a1"))
                .thenReturn(Optional.of(definition("urn:uuid:a1", CredentialDefinitionStatus.ACTIVE)));

        CredentialDefinitionConflictException ex = assertThrows(CredentialDefinitionConflictException.class,
                () -> service.update("urn:uuid:a1", validUpdateCommand()));
        assertTrue(ex.getMessage().contains("Deactivate"));
        verify(definitionRepository, never()).save(any());
    }

    @Test
    @DisplayName("update() throws conflict when status is REVOKED")
    void update_revokedDefinition_throwsConflict() {
        when(definitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, "urn:uuid:r1"))
                .thenReturn(Optional.of(definition("urn:uuid:r1", CredentialDefinitionStatus.REVOKED)));

        assertThrows(CredentialDefinitionConflictException.class,
                () -> service.update("urn:uuid:r1", validUpdateCommand()));
        verify(definitionRepository, never()).save(any());
    }

    @Test
    @DisplayName("update() throws conflict when issuedCount > 0 even in DRAFT state")
    void update_draftAlreadyIssued_throwsConflict() {
        when(definitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, "urn:uuid:d2"))
                .thenReturn(Optional.of(definition("urn:uuid:d2", CredentialDefinitionStatus.DRAFT)));
        when(issuedRepository.countByParticipantContextIdAndCredentialDefinitionId(PARTICIPANT_ID, "urn:uuid:d2"))
                .thenReturn(2L);

        assertThrows(CredentialDefinitionConflictException.class,
                () -> service.update("urn:uuid:d2", validUpdateCommand()));
        verify(definitionRepository, never()).save(any());
    }

    @Test
    @DisplayName("update() throws conflict when pendingRequestCount > 0")
    void update_draftWithPendingRequests_throwsConflict() {
        when(definitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, "urn:uuid:d3"))
                .thenReturn(Optional.of(definition("urn:uuid:d3", CredentialDefinitionStatus.DRAFT)));
        when(issuedRepository.countByParticipantContextIdAndCredentialDefinitionId(PARTICIPANT_ID, "urn:uuid:d3"))
                .thenReturn(0L);
        when(requestRepository.countByParticipantContextIdAndCredentialIdsContainingAndStatusIn(
                PARTICIPANT_ID, "urn:uuid:d3", OPEN_STATUSES)).thenReturn(1L);

        assertThrows(CredentialDefinitionConflictException.class,
                () -> service.update("urn:uuid:d3", validUpdateCommand()));
        verify(definitionRepository, never()).save(any());
    }

    @Test
    @DisplayName("activate() transitions DRAFT to ACTIVE, sets activatedAt, and audits")
    void activate_draftToActive_succeeds() {
        when(definitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, "urn:uuid:d1"))
                .thenReturn(Optional.of(definition("urn:uuid:d1", CredentialDefinitionStatus.DRAFT)));
        when(definitionRepository.save(any(CredentialDefinition.class))).thenAnswer(inv -> inv.getArgument(0));

        CredentialDefinitionService.CredentialDefinitionView view = service.activate("urn:uuid:d1");

        assertEquals(CredentialDefinitionStatus.ACTIVE, view.definition().getStatus());
        assertNotNull(view.definition().getActivatedAt());
        verify(auditPublisher).publishEvent(eq(PARTICIPANT_ID), eq(DcpAuditEventType.CREDENTIAL_DEFINITION_ACTIVATED),
                any(), eq("issuer"), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("activate() rejects REVOKED definition with conflict")
    void activate_revoked_throwsConflict() {
        when(definitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, "urn:uuid:r1"))
                .thenReturn(Optional.of(definition("urn:uuid:r1", CredentialDefinitionStatus.REVOKED)));

        assertThrows(CredentialDefinitionConflictException.class, () -> service.activate("urn:uuid:r1"));
    }

    @Test
    @DisplayName("deactivate() transitions ACTIVE to DRAFT and audits")
    void deactivate_activeToDraft_succeeds() {
        when(definitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, "urn:uuid:a1"))
                .thenReturn(Optional.of(definition("urn:uuid:a1", CredentialDefinitionStatus.ACTIVE)));
        when(definitionRepository.save(any(CredentialDefinition.class))).thenAnswer(inv -> inv.getArgument(0));

        CredentialDefinitionService.CredentialDefinitionView view = service.deactivate("urn:uuid:a1");

        assertEquals(CredentialDefinitionStatus.DRAFT, view.definition().getStatus());
        verify(auditPublisher).publishEvent(eq(PARTICIPANT_ID), eq(DcpAuditEventType.CREDENTIAL_DEFINITION_DEACTIVATED),
                any(), eq("issuer"), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("deleteOrRevoke() hard-deletes unissued definition with no open requests")
    void deleteOrRevoke_unissued_hardDeletes() {
        when(definitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, "urn:uuid:d1"))
                .thenReturn(Optional.of(definition("urn:uuid:d1", CredentialDefinitionStatus.DRAFT)));
        when(issuedRepository.countByParticipantContextIdAndCredentialDefinitionId(PARTICIPANT_ID, "urn:uuid:d1"))
                .thenReturn(0L);
        when(requestRepository.countByParticipantContextIdAndCredentialIdsContainingAndStatusIn(
                PARTICIPANT_ID, "urn:uuid:d1", OPEN_STATUSES)).thenReturn(0L);

        CredentialDefinitionService.DeleteResult result = service.deleteOrRevoke("urn:uuid:d1");

        assertEquals(CredentialDefinitionService.DeleteOutcome.HARD_DELETED, result.outcome());
        assertEquals(0, result.revokedCount());
        verify(definitionRepository).deleteByParticipantContextIdAndId(PARTICIPANT_ID, "urn:uuid:d1");
        verify(auditPublisher).publishEvent(eq(PARTICIPANT_ID), eq(DcpAuditEventType.CREDENTIAL_DEFINITION_DELETED),
                any(), eq("issuer"), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("deleteOrRevoke() rejects unissued definition when open requests exist")
    void deleteOrRevoke_unissuedWithOpenRequests_throwsConflict() {
        when(definitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, "urn:uuid:d1"))
                .thenReturn(Optional.of(definition("urn:uuid:d1", CredentialDefinitionStatus.DRAFT)));
        when(issuedRepository.countByParticipantContextIdAndCredentialDefinitionId(PARTICIPANT_ID, "urn:uuid:d1"))
                .thenReturn(0L);
        when(requestRepository.countByParticipantContextIdAndCredentialIdsContainingAndStatusIn(
                PARTICIPANT_ID, "urn:uuid:d1", OPEN_STATUSES)).thenReturn(2L);

        assertThrows(CredentialDefinitionConflictException.class, () -> service.deleteOrRevoke("urn:uuid:d1"));
        verify(definitionRepository, never()).deleteByParticipantContextIdAndId(any(), any());
    }

    @Test
    @DisplayName("deleteOrRevoke() cascade-revokes issued credentials grouped by statusListId and marks REVOKED")
    void deleteOrRevoke_issued_cascadeRevokesAndSoftDeletes() {
        String defId = "urn:uuid:issued-1";
        IssuedCredential c1 = IssuedCredential.Builder.newInstance()
                .participantContextId(PARTICIPANT_ID).credentialDefinitionId(defId)
                .credentialType("MembershipCredential").requestId("req-1")
                .holderDid("did:web:h1").statusListId("list-A").statusListIndex(0).build();
        IssuedCredential c2 = IssuedCredential.Builder.newInstance()
                .participantContextId(PARTICIPANT_ID).credentialDefinitionId(defId)
                .credentialType("MembershipCredential").requestId("req-2")
                .holderDid("did:web:h2").statusListId("list-A").statusListIndex(3).build();
        IssuedCredential c3 = IssuedCredential.Builder.newInstance()
                .participantContextId(PARTICIPANT_ID).credentialDefinitionId(defId)
                .credentialType("MembershipCredential").requestId("req-3")
                .holderDid("did:web:h3").statusListId("list-B").statusListIndex(1).build();

        when(definitionRepository.findByParticipantContextIdAndId(PARTICIPANT_ID, defId))
                .thenReturn(Optional.of(definition(defId, CredentialDefinitionStatus.ACTIVE)));
        when(issuedRepository.countByParticipantContextIdAndCredentialDefinitionId(PARTICIPANT_ID, defId))
                .thenReturn(3L);
        when(issuedRepository.findByParticipantContextIdAndCredentialDefinitionIdAndRevokedFalse(PARTICIPANT_ID, defId))
                .thenReturn(List.of(c1, c2, c3));
        when(statusListService.revokeAll(PARTICIPANT_ID, "list-A", List.of(0, 3))).thenReturn(2);
        when(statusListService.revokeAll(PARTICIPANT_ID, "list-B", List.of(1))).thenReturn(1);
        when(definitionRepository.save(any(CredentialDefinition.class))).thenAnswer(inv -> inv.getArgument(0));

        CredentialDefinitionService.DeleteResult result = service.deleteOrRevoke(defId);

        assertEquals(CredentialDefinitionService.DeleteOutcome.REVOKED, result.outcome());
        assertEquals(3, result.revokedCount());
        assertTrue(c1.isRevoked());
        assertTrue(c2.isRevoked());
        assertTrue(c3.isRevoked());
        verify(issuedRepository).saveAll(List.of(c1, c2, c3));
        ArgumentCaptor<CredentialDefinition> defCaptor = ArgumentCaptor.forClass(CredentialDefinition.class);
        verify(definitionRepository).save(defCaptor.capture());
        assertEquals(CredentialDefinitionStatus.REVOKED, defCaptor.getValue().getStatus());
        assertNotNull(defCaptor.getValue().getRevokedAt());
        verify(auditPublisher).publishEvent(eq(PARTICIPANT_ID), eq(DcpAuditEventType.CREDENTIAL_DEFINITION_REVOKED),
                any(), eq("issuer"), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("getOptions() returns supported profiles, default profile, and binding methods")
    void getOptions_returnsSupportedProtocolOptions() {
        CredentialDefinitionService.CredentialOptions options = service.getOptions();

        assertEquals(List.of("vc20-bssl/jwt", "vc11-sl2021/jwt"), options.profiles());
        assertEquals("vc20-bssl/jwt", options.defaultProfile());
        assertEquals(List.of("did:web", "did:key"), options.bindingMethods());
    }

    @Test
    @DisplayName("listIssuedCredentials() verifies definition exists and returns records newest first")
    void listIssuedCredentials_verifiesExistenceAndReturnsRecords() {
        String defId = "urn:uuid:c1";
        IssuedCredential record = IssuedCredential.Builder.newInstance()
                .participantContextId(PARTICIPANT_ID).credentialDefinitionId(defId)
                .credentialType("MembershipCredential").requestId("req-1")
                .holderDid("did:web:h1").build();
        when(definitionRepository.existsByParticipantContextIdAndId(PARTICIPANT_ID, defId)).thenReturn(true);
        when(issuedRepository.findByParticipantContextIdAndCredentialDefinitionIdOrderByIssuedAtDesc(
                PARTICIPANT_ID, defId)).thenReturn(List.of(record));

        List<IssuedCredential> results = service.listIssuedCredentials(defId);

        assertEquals(1, results.size());
        assertEquals(record, results.get(0));
    }

    @Test
    @DisplayName("listIssuedCredentials() throws NoSuchElementException when definition is missing")
    void listIssuedCredentials_missingDefinition_throwsNotFound() {
        when(definitionRepository.existsByParticipantContextIdAndId(PARTICIPANT_ID, "missing")).thenReturn(false);

        assertThrows(NoSuchElementException.class, () -> service.listIssuedCredentials("missing"));
    }
}
