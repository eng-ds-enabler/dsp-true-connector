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
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Manages CRUD, lifecycle transitions ({@code DRAFT}, {@code ACTIVE}, {@code REVOKED}), post-issuance
 * edit guards, and batch cascade revocation for issuer {@link CredentialDefinition}s.
 */
@Service
@Slf4j
public class CredentialDefinitionService {

    private static final String ISSUER_SOURCE = "issuer";
    private static final Set<CredentialStatus> OPEN_REQUEST_STATUSES =
            Set.of(CredentialStatus.PENDING, CredentialStatus.RECEIVED);
    private static final List<String> SUPPORTED_PROFILES = List.of(
            ProfileId.VC20_BSSL_JWT.getSpecAlias(),
            ProfileId.VC11_SL2021_JWT.getSpecAlias());
    private static final List<String> SUPPORTED_BINDING_METHODS = List.of("did:web", "did:key");

    private final CredentialDefinitionRepository definitionRepository;
    private final IssuedCredentialRepository issuedRepository;
    private final CredentialRequestRepository requestRepository;
    private final StatusListService statusListService;
    private final DcpAuditEventPublisher auditPublisher;
    private final IssuerIdentity issuerIdentity;

    /**
     * Creates the credential definition management service.
     *
     * @param definitionRepository repository for credential definitions
     * @param issuedRepository repository for issued credential ledger entries
     * @param requestRepository repository for credential requests
     * @param statusListService service for batch status-list revocation
     * @param auditPublisher audit event publisher
     * @param issuerIdentity issuer participant identity
     */
    public CredentialDefinitionService(CredentialDefinitionRepository definitionRepository,
                                       IssuedCredentialRepository issuedRepository,
                                       CredentialRequestRepository requestRepository,
                                       StatusListService statusListService,
                                       DcpAuditEventPublisher auditPublisher,
                                       IssuerIdentity issuerIdentity) {
        this.definitionRepository = definitionRepository;
        this.issuedRepository = issuedRepository;
        this.requestRepository = requestRepository;
        this.statusListService = statusListService;
        this.auditPublisher = auditPublisher;
        this.issuerIdentity = issuerIdentity;
    }

    /**
     * Creates a new credential definition in {@link CredentialDefinitionStatus#DRAFT} status.
     *
     * @param command the creation payload
     * @return the persisted definition view with computed guard metadata
     * @throws CredentialDefinitionConflictException if a definition with the same ID already exists
     */
    public CredentialDefinitionView create(CreateCommand command) {
        Objects.requireNonNull(command, "command");
        String participantContextId = issuerIdentity.participantContextId();

        Instant now = Instant.now();
        CredentialDefinition definition = CredentialDefinition.Builder.newInstance()
                .id(command.id())
                .participantContextId(participantContextId)
                .credentialType(command.credentialType())
                .credentialSchema(command.credentialSchema())
                .offerReason(command.offerReason())
                .bindingMethods(command.bindingMethods())
                .profile(command.profile())
                .issuancePolicy(command.issuancePolicy())
                .defaultClaims(command.defaultClaims())
                .claimRules(command.claimRules())
                .status(CredentialDefinitionStatus.DRAFT)
                .createdAt(now)
                .updatedAt(now)
                .build();

        if (definitionRepository.existsByParticipantContextIdAndId(participantContextId, definition.getId())) {
            throw new CredentialDefinitionConflictException(
                    "Credential definition already exists with id: " + definition.getId());
        }

        CredentialDefinition saved = definitionRepository.save(definition);
        publishDefinitionAudit(participantContextId, DcpAuditEventType.CREDENTIAL_DEFINITION_CREATED,
                "Credential definition created: " + saved.getId(), saved, Map.of("definitionId", saved.getId()));
        return toView(participantContextId, saved);
    }

    /**
     * Lists credential definitions for the issuer's participant context, optionally filtered by status.
     *
     * @param status optional lifecycle status filter
     * @return credential definition views ordered newest first
     */
    public List<CredentialDefinitionView> list(Optional<CredentialDefinitionStatus> status) {
        String participantContextId = issuerIdentity.participantContextId();
        List<CredentialDefinition> definitions = status
                .map(s -> definitionRepository.findByParticipantContextIdAndStatusOrderByCreatedAtDesc(
                        participantContextId, s))
                .orElseGet(() -> definitionRepository.findByParticipantContextIdOrderByCreatedAtDesc(
                        participantContextId));
        return definitions.stream()
                .map(def -> toView(participantContextId, def))
                .toList();
    }

    /**
     * Retrieves a single credential definition with computed guard metadata.
     *
     * @param id the credential definition ID
     * @return the definition view
     * @throws NoSuchElementException if the definition does not exist for this participant
     */
    public CredentialDefinitionView get(String id) {
        String participantContextId = issuerIdentity.participantContextId();
        CredentialDefinition definition = requireDefinition(participantContextId, id);
        return toView(participantContextId, definition);
    }

    /**
     * Updates an existing credential definition if and only if it is in {@link CredentialDefinitionStatus#DRAFT}
     * status, has never been issued, and has no open credential requests referencing it.
     *
     * @param id the credential definition ID
     * @param command the update payload
     * @return the updated definition view
     * @throws NoSuchElementException if the definition does not exist
     * @throws CredentialDefinitionConflictException if the definition is active, revoked, issued, or has open requests
     */
    public CredentialDefinitionView update(String id, UpdateCommand command) {
        Objects.requireNonNull(command, "command");
        String participantContextId = issuerIdentity.participantContextId();
        CredentialDefinition existing = requireDefinition(participantContextId, id);

        if (existing.getStatus() == CredentialDefinitionStatus.REVOKED) {
            throw new CredentialDefinitionConflictException("Revoked credential definitions cannot be updated");
        }
        if (existing.getStatus() == CredentialDefinitionStatus.ACTIVE) {
            throw new CredentialDefinitionConflictException("Deactivate credential definition before updating");
        }

        long issuedCount = issuedRepository.countByParticipantContextIdAndCredentialDefinitionId(
                participantContextId, id);
        if (issuedCount > 0) {
            throw new CredentialDefinitionConflictException(
                    "Cannot update credential definition after issuance to " + issuedCount + " holder(s)");
        }

        long pendingCount = requestRepository.countByParticipantContextIdAndCredentialIdsContainingAndStatusIn(
                participantContextId, id, OPEN_REQUEST_STATUSES);
        if (pendingCount > 0) {
            throw new CredentialDefinitionConflictException(
                    "Cannot update credential definition while " + pendingCount + " open request(s) reference it");
        }

        CredentialDefinition updated = CredentialDefinition.Builder.newInstance()
                .id(existing.getId())
                .participantContextId(participantContextId)
                .credentialType(command.credentialType())
                .credentialSchema(command.credentialSchema())
                .offerReason(command.offerReason())
                .bindingMethods(command.bindingMethods())
                .profile(command.profile())
                .issuancePolicy(command.issuancePolicy())
                .defaultClaims(command.defaultClaims())
                .claimRules(command.claimRules())
                .status(CredentialDefinitionStatus.DRAFT)
                .createdAt(existing.getCreatedAt())
                .updatedAt(Instant.now())
                .activatedAt(existing.getActivatedAt())
                .revokedAt(existing.getRevokedAt())
                .version(existing.getVersion())
                .build();

        CredentialDefinition saved = definitionRepository.save(updated);
        publishDefinitionAudit(participantContextId, DcpAuditEventType.CREDENTIAL_DEFINITION_UPDATED,
                "Credential definition updated: " + saved.getId(), saved, Map.of("definitionId", saved.getId()));
        return toView(participantContextId, saved);
    }

    /**
     * Activates a {@link CredentialDefinitionStatus#DRAFT} credential definition so it appears in issuer metadata
     * and becomes eligible for issuance.
     *
     * @param id the credential definition ID
     * @return the activated definition view
     * @throws NoSuchElementException if the definition does not exist
     * @throws CredentialDefinitionConflictException if the definition is permanently {@code REVOKED}
     */
    public CredentialDefinitionView activate(String id) {
        String participantContextId = issuerIdentity.participantContextId();
        CredentialDefinition existing = requireDefinition(participantContextId, id);

        if (existing.getStatus() == CredentialDefinitionStatus.REVOKED) {
            throw new CredentialDefinitionConflictException("Revoked credential definitions cannot be reactivated");
        }
        if (existing.getStatus() == CredentialDefinitionStatus.ACTIVE) {
            return toView(participantContextId, existing);
        }

        Instant now = Instant.now();
        CredentialDefinition activated = copyWithStatus(existing, CredentialDefinitionStatus.ACTIVE, now, now,
                existing.getRevokedAt());
        CredentialDefinition saved = definitionRepository.save(activated);
        publishDefinitionAudit(participantContextId, DcpAuditEventType.CREDENTIAL_DEFINITION_ACTIVATED,
                "Credential definition activated: " + saved.getId(), saved, Map.of("definitionId", saved.getId()));
        return toView(participantContextId, saved);
    }

    /**
     * Deactivates an {@link CredentialDefinitionStatus#ACTIVE} credential definition back to
     * {@link CredentialDefinitionStatus#DRAFT}, removing it from issuer metadata.
     *
     * @param id the credential definition ID
     * @return the deactivated definition view
     * @throws NoSuchElementException if the definition does not exist
     * @throws CredentialDefinitionConflictException if the definition is permanently {@code REVOKED}
     */
    public CredentialDefinitionView deactivate(String id) {
        String participantContextId = issuerIdentity.participantContextId();
        CredentialDefinition existing = requireDefinition(participantContextId, id);

        if (existing.getStatus() == CredentialDefinitionStatus.REVOKED) {
            throw new CredentialDefinitionConflictException("Revoked credential definitions cannot be deactivated");
        }
        if (existing.getStatus() == CredentialDefinitionStatus.DRAFT) {
            return toView(participantContextId, existing);
        }

        CredentialDefinition deactivated = copyWithStatus(existing, CredentialDefinitionStatus.DRAFT, Instant.now(),
                existing.getActivatedAt(), existing.getRevokedAt());
        CredentialDefinition saved = definitionRepository.save(deactivated);
        publishDefinitionAudit(participantContextId, DcpAuditEventType.CREDENTIAL_DEFINITION_DEACTIVATED,
                "Credential definition deactivated: " + saved.getId(), saved, Map.of("definitionId", saved.getId()));
        return toView(participantContextId, saved);
    }

    /**
     * Permanently deletes an unissued definition, or cascade-revokes all issued credentials and marks the
     * definition {@link CredentialDefinitionStatus#REVOKED} when at least one credential has been issued.
     *
     * @param id the credential definition ID
     * @return the delete or cascade-revoke outcome summary
     * @throws NoSuchElementException if the definition does not exist
     * @throws CredentialDefinitionConflictException if an unissued definition still has open requests
     */
    public DeleteResult deleteOrRevoke(String id) {
        String participantContextId = issuerIdentity.participantContextId();
        CredentialDefinition existing = requireDefinition(participantContextId, id);

        long issuedCount = issuedRepository.countByParticipantContextIdAndCredentialDefinitionId(
                participantContextId, id);
        if (issuedCount == 0) {
            long pendingCount = requestRepository.countByParticipantContextIdAndCredentialIdsContainingAndStatusIn(
                    participantContextId, id, OPEN_REQUEST_STATUSES);
            if (pendingCount > 0) {
                throw new CredentialDefinitionConflictException(
                        "Cannot delete credential definition while " + pendingCount + " open request(s) reference it");
            }
            definitionRepository.deleteByParticipantContextIdAndId(participantContextId, id);
            publishDefinitionAudit(participantContextId, DcpAuditEventType.CREDENTIAL_DEFINITION_DELETED,
                    "Credential definition deleted: " + id, existing, Map.of("definitionId", id));
            return new DeleteResult(DeleteOutcome.HARD_DELETED, 0);
        }

        List<IssuedCredential> activeIssued =
                issuedRepository.findByParticipantContextIdAndCredentialDefinitionIdAndRevokedFalse(
                        participantContextId, id);

        Map<String, List<Integer>> indicesByList = new LinkedHashMap<>();
        for (IssuedCredential record : activeIssued) {
            if (record.getStatusListId() != null && record.getStatusListIndex() != null) {
                indicesByList.computeIfAbsent(record.getStatusListId(), k -> new ArrayList<>())
                        .add(record.getStatusListIndex());
            }
        }

        int revokedCount = 0;
        for (Map.Entry<String, List<Integer>> entry : indicesByList.entrySet()) {
            revokedCount += statusListService.revokeAll(participantContextId, entry.getKey(), entry.getValue());
        }

        Instant now = Instant.now();
        if (!activeIssued.isEmpty()) {
            for (IssuedCredential record : activeIssued) {
                record.markRevoked(now);
            }
            issuedRepository.saveAll(activeIssued);
        }

        Instant revokedAt = existing.getRevokedAt() != null ? existing.getRevokedAt() : now;
        CredentialDefinition revokedDef = copyWithStatus(existing, CredentialDefinitionStatus.REVOKED, now,
                existing.getActivatedAt(), revokedAt);
        definitionRepository.save(revokedDef);

        publishDefinitionAudit(participantContextId, DcpAuditEventType.CREDENTIAL_DEFINITION_REVOKED,
                "Credential definition revoked: " + id + " (" + revokedCount + " issued credential(s) revoked)",
                revokedDef, Map.of("definitionId", id, "revokedCount", revokedCount));
        log.info("Revoked credential definition '{}' and cascade-revoked {} issued credential(s)", id, revokedCount);
        return new DeleteResult(DeleteOutcome.REVOKED, revokedCount);
    }

    /**
     * Returns protocol options (supported profiles, default profile, and supported DID binding methods)
     * so clients do not hardcode DCP constants.
     *
     * @return the supported options
     */
    public CredentialOptions getOptions() {
        return new CredentialOptions(
                SUPPORTED_PROFILES,
                ProfileId.VC20_BSSL_JWT.getSpecAlias(),
                SUPPORTED_BINDING_METHODS);
    }

    /**
     * Lists all issued credential ledger records for a credential definition ordered newest first.
     *
     * @param id the credential definition ID
     * @return issued credential records ordered by issuance time descending
     * @throws NoSuchElementException if the definition does not exist for this participant
     */
    public List<IssuedCredential> listIssuedCredentials(String id) {
        String participantContextId = issuerIdentity.participantContextId();
        if (!definitionRepository.existsByParticipantContextIdAndId(participantContextId, id)) {
            throw new NoSuchElementException("Credential definition not found: " + id);
        }
        return issuedRepository.findByParticipantContextIdAndCredentialDefinitionIdOrderByIssuedAtDesc(
                participantContextId, id);
    }

    private CredentialDefinition requireDefinition(String participantContextId, String id) {
        if (id == null || id.isBlank()) {
            throw new NoSuchElementException("Credential definition not found");
        }
        return definitionRepository.findByParticipantContextIdAndId(participantContextId, id)
                .orElseThrow(() -> new NoSuchElementException("Credential definition not found: " + id));
    }

    private CredentialDefinitionView toView(String participantContextId, CredentialDefinition definition) {
        String id = definition.getId();
        long issuedCount = issuedRepository.countByParticipantContextIdAndCredentialDefinitionId(
                participantContextId, id);
        long activeIssuedCount = issuedRepository.countByParticipantContextIdAndCredentialDefinitionIdAndRevokedFalse(
                participantContextId, id);
        long revokedIssuedCount = Math.max(0L, issuedCount - activeIssuedCount);
        long pendingRequestCount = requestRepository.countByParticipantContextIdAndCredentialIdsContainingAndStatusIn(
                participantContextId, id, OPEN_REQUEST_STATUSES);

        String nonEditableReason = computeNonEditableReason(definition.getStatus(), issuedCount, pendingRequestCount);
        boolean editable = nonEditableReason == null;
        DeleteAction deleteAction = issuedCount > 0 ? DeleteAction.CASCADE_REVOKE : DeleteAction.HARD_DELETE;

        return new CredentialDefinitionView(
                definition,
                issuedCount,
                activeIssuedCount,
                revokedIssuedCount,
                pendingRequestCount,
                editable,
                nonEditableReason,
                deleteAction);
    }

    private static String computeNonEditableReason(
            CredentialDefinitionStatus status, long issuedCount, long pendingRequestCount) {
        if (status == CredentialDefinitionStatus.REVOKED) {
            return "Revoked credential definitions cannot be updated";
        }
        if (status == CredentialDefinitionStatus.ACTIVE) {
            return "Deactivate credential definition before updating";
        }
        if (issuedCount > 0) {
            return "Cannot update credential definition after issuance to " + issuedCount + " holder(s)";
        }
        if (pendingRequestCount > 0) {
            return "Cannot update credential definition while " + pendingRequestCount + " open request(s) reference it";
        }
        return null;
    }

    private static CredentialDefinition copyWithStatus(
            CredentialDefinition source,
            CredentialDefinitionStatus newStatus,
            Instant updatedAt,
            Instant activatedAt,
            Instant revokedAt) {
        return CredentialDefinition.Builder.newInstance()
                .id(source.getId())
                .participantContextId(source.getParticipantContextId())
                .credentialType(source.getCredentialType())
                .credentialSchema(source.getCredentialSchema())
                .offerReason(source.getOfferReason())
                .bindingMethods(source.getBindingMethods())
                .profile(source.getProfile())
                .issuancePolicy(source.getIssuancePolicy())
                .defaultClaims(source.getDefaultClaims())
                .claimRules(source.getClaimRules())
                .status(newStatus)
                .createdAt(source.getCreatedAt())
                .updatedAt(updatedAt)
                .activatedAt(activatedAt)
                .revokedAt(revokedAt)
                .version(source.getVersion())
                .build();
    }

    private void publishDefinitionAudit(String participantContextId,
                                        DcpAuditEventType eventType,
                                        String description,
                                        CredentialDefinition definition,
                                        Map<String, Object> details) {
        auditPublisher.publishEvent(
                participantContextId,
                eventType,
                description,
                ISSUER_SOURCE,
                null,
                null,
                List.of(definition.getCredentialType()),
                null,
                details);
    }

    /** Action that {@code DELETE} will execute for a credential definition. */
    public enum DeleteAction {
        /** Permanently removes an unissued definition. */
        HARD_DELETE,
        /** Cascade-revokes all issued credentials and marks the definition {@code REVOKED}. */
        CASCADE_REVOKE
    }

    /** Result outcome of {@link #deleteOrRevoke(String)}. */
    public enum DeleteOutcome {
        /** Definition was permanently removed from MongoDB. */
        HARD_DELETED,
        /** Definition was soft-deleted as {@code REVOKED} and issued credentials were revoked. */
        REVOKED
    }

    /**
     * Command for creating a new credential definition.
     *
     * @param id optional explicit ID (auto-generated {@code urn:uuid:...} when omitted)
     * @param credentialType Verifiable Credential type
     * @param credentialSchema schema URI
     * @param offerReason offer reason
     * @param bindingMethods supported DID binding methods
     * @param profile DCP profile alias
     * @param issuancePolicy optional ODRL/PE issuance policy
     * @param defaultClaims optional default subject claims
     * @param claimRules optional hybrid claim rules
     */
    public record CreateCommand(
            String id,
            String credentialType,
            String credentialSchema,
            String offerReason,
            List<String> bindingMethods,
            String profile,
            Map<String, Object> issuancePolicy,
            Map<String, Object> defaultClaims,
            List<ClaimRule> claimRules) {
    }

    /**
     * Command for updating an editable {@code DRAFT} credential definition.
     *
     * @param credentialType Verifiable Credential type
     * @param credentialSchema schema URI
     * @param offerReason offer reason
     * @param bindingMethods supported DID binding methods
     * @param profile DCP profile alias
     * @param issuancePolicy optional ODRL/PE issuance policy
     * @param defaultClaims optional default subject claims
     * @param claimRules optional hybrid claim rules
     */
    public record UpdateCommand(
            String credentialType,
            String credentialSchema,
            String offerReason,
            List<String> bindingMethods,
            String profile,
            Map<String, Object> issuancePolicy,
            Map<String, Object> defaultClaims,
            List<ClaimRule> claimRules) {
    }

    /**
     * Projection of a {@link CredentialDefinition} enriched with issuance counts and UI guard flags.
     *
     * @param definition the persisted credential definition
     * @param issuedCount total issued credentials from this definition
     * @param activeIssuedCount non-revoked issued credentials from this definition
     * @param revokedIssuedCount revoked issued credentials from this definition
     * @param pendingRequestCount open (PENDING/RECEIVED) requests referencing this definition
     * @param editable whether the definition may currently be updated
     * @param nonEditableReason human-readable reason when {@code editable} is {@code false}
     * @param deleteAction whether deleting will hard-delete or cascade-revoke
     */
    public record CredentialDefinitionView(
            CredentialDefinition definition,
            long issuedCount,
            long activeIssuedCount,
            long revokedIssuedCount,
            long pendingRequestCount,
            boolean editable,
            String nonEditableReason,
            DeleteAction deleteAction) {
    }

    /**
     * Summary returned by {@link #deleteOrRevoke(String)}.
     *
     * @param outcome whether the definition was hard-deleted or cascade-revoked
     * @param revokedCount number of issued credential status entries newly revoked
     */
    public record DeleteResult(DeleteOutcome outcome, int revokedCount) {
    }

    /**
     * Supported protocol options exposed to admin UI forms.
     *
     * @param profiles supported DCP profile spec aliases
     * @param defaultProfile recommended default profile alias
     * @param bindingMethods supported DID binding methods
     */
    public record CredentialOptions(
            List<String> profiles,
            String defaultProfile,
            List<String> bindingMethods) {
    }
}
