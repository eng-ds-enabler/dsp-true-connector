package it.eng.dcp.issuer.service.api;

import it.eng.dcp.common.audit.DcpAuditEvent;
import it.eng.dcp.common.audit.DcpAuditEventType;
import it.eng.dcp.common.model.CredentialMessage;
import it.eng.dcp.common.model.CredentialRequest;
import it.eng.dcp.common.model.CredentialStatus;
import it.eng.dcp.common.model.IssuerMetadata;
import it.eng.dcp.common.repository.CredentialRequestRepository;
import it.eng.dcp.common.repository.DcpAuditEventRepository;
import it.eng.dcp.common.service.audit.DcpAuditEventPublisher;
import it.eng.dcp.issuer.model.IssuedCredential;
import it.eng.dcp.issuer.model.StatusList;
import it.eng.dcp.issuer.repository.IssuedCredentialRepository;
import it.eng.dcp.issuer.service.CredentialDeliveryService;
import it.eng.dcp.issuer.service.CredentialIssuanceException;
import it.eng.dcp.issuer.service.CredentialIssuanceService;
import it.eng.dcp.issuer.service.CredentialMetadataService;
import it.eng.dcp.issuer.service.IssuerService;
import it.eng.dcp.issuer.service.IssuerIdentity;
import it.eng.dcp.issuer.service.StatusListService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;

@Service
@Slf4j
public class IssuerAPIService {

    private static final String ISSUER_SOURCE = "issuer";

    private final CredentialRequestRepository requestRepository;
    private final CredentialIssuanceService issuanceService;
    private final CredentialDeliveryService deliveryService;
    private final DcpAuditEventPublisher auditPublisher;
    private final DcpAuditEventRepository auditEventRepository;
    private final CredentialMetadataService metadataService;
    private final StatusListService statusListService;
    private final IssuerIdentity issuerIdentity;
    private final IssuedCredentialRepository issuedCredentialRepository;

    public IssuerAPIService(CredentialRequestRepository requestRepository,
                            CredentialIssuanceService issuanceService,
                            CredentialDeliveryService deliveryService,
                            DcpAuditEventPublisher auditPublisher,
                            DcpAuditEventRepository auditEventRepository,
                            CredentialMetadataService metadataService,
                            StatusListService statusListService,
                            IssuerIdentity issuerIdentity,
                            IssuedCredentialRepository issuedCredentialRepository) {
        this.requestRepository = requestRepository;
        this.issuanceService = issuanceService;
        this.deliveryService = deliveryService;
        this.auditPublisher = auditPublisher;
        this.auditEventRepository = auditEventRepository;
        this.metadataService = metadataService;
        this.statusListService = statusListService;
        this.issuerIdentity = issuerIdentity;
        this.issuedCredentialRepository = issuedCredentialRepository;
    }

    /**
     * Lists credential requests for the Issuer's participant context, optionally filtered by status.
     *
     * @param status optional status filter
     * @return credential requests ordered newest first
     */
    public List<CredentialRequest> listCredentialRequests(Optional<CredentialStatus> status) {
        String participantContextId = issuerIdentity.participant().id();
        return status
                .map(s -> requestRepository.findByParticipantContextIdAndStatusOrderByCreatedAtDesc(
                        participantContextId, s))
                .orElseGet(() -> requestRepository.findByParticipantContextIdOrderByCreatedAtDesc(participantContextId));
    }

    /**
     * Retrieves a single credential request by its issuer PID for the Issuer's participant context.
     *
     * @param requestId the issuerPid identifier of the credential request
     * @return the credential request if present
     */
    public Optional<CredentialRequest> getCredentialRequest(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            return Optional.empty();
        }
        return requestRepository.findByParticipantContextIdAndIssuerPid(
                issuerIdentity.participant().id(), requestId);
    }

    /**
     * Lists all status lists owned by the Issuer ordered newest first.
     *
     * @return status lists owned by the Issuer
     */
    public List<StatusList> listStatusLists() {
        return statusListService.listStatusLists(issuerIdentity.participant().id());
    }

    /**
     * Retrieves a single status list owned by the Issuer.
     *
     * @param listId the status list ID
     * @return the matching status list if present
     */
    public Optional<StatusList> getStatusList(String listId) {
        return statusListService.getStatusList(issuerIdentity.participant().id(), listId);
    }

    /**
     * Returns the Issuer metadata including supported credential configurations.
     *
     * @return the Issuer metadata document
     */
    public IssuerMetadata getIssuerMetadata() {
        return metadataService.buildIssuerMetadata();
    }

    /**
     * Lists audit events for the Issuer's participant context, optionally filtered by event type.
     *
     * @param eventType optional event type filter
     * @return audit events ordered newest first
     */
    public List<DcpAuditEvent> listAuditEvents(Optional<DcpAuditEventType> eventType) {
        String participantContextId = issuerIdentity.participant().id();
        return eventType
                .map(type -> auditEventRepository.findByParticipantContextIdAndEventTypeOrderByTimestampDesc(
                        participantContextId, type))
                .orElseGet(() -> auditEventRepository.findByParticipantContextIdOrderByTimestampDesc(
                        participantContextId));
    }

    /**
     * Approve and deliver credentials for a pending credential request.
     *
     * @param requestId The issuerPid identifier of the credential request
     * @param customClaims Optional custom claims to include in generated credentials (e.g., country_code, role)
     * @param constraintsData Optional constraints to verify before issuance
     * @param providedCredentials Optional list of manually provided credentials (can be null for auto-generation)
     * @return ApprovalResult containing success status and metadata
     * @throws NoSuchElementException if the request does not exist
     * @throws IllegalArgumentException if the request is invalid or constraint verification fails
     */
    public IssuerService.ApprovalResult approveAndDeliverCredentials(String requestId,
                                                                     Map<String, Object> customClaims,
                                                                     List<Map<String, Object>> constraintsData,
                                                                     List<Map<String, Object>> providedCredentials) {
        if (requestId == null || requestId.isBlank()) {
            throw new IllegalArgumentException("requestId is required");
        }

        CredentialRequest credentialRequest = requestRepository.findByParticipantContextIdAndIssuerPid(
                        issuerIdentity.participant().id(), requestId)
                .orElseThrow(() -> new NoSuchElementException("Credential request not found: " + requestId));

        List<CredentialMessage.CredentialContainer> credentials;
        List<IssuedCredential> issuedRecords = List.of();

        if (providedCredentials != null && !providedCredentials.isEmpty()) {
            // Manual credential provision
            log.info("Using manually provided credentials for request {}", requestId);
            credentials = convertToCredentialContainers(providedCredentials);
        } else {
            // Auto-generate credentials with custom claims, constraints, and metadata
            log.info("Auto-generating credentials for request {} based on requested credential IDs: {}",
                    requestId, credentialRequest.getCredentialIds());

            if (customClaims != null && !customClaims.isEmpty()) {
                log.info("Including custom claims in credentials: {}", customClaims.keySet());
            }

            if (constraintsData != null && !constraintsData.isEmpty()) {
                log.info("Applying {} constraints to credential generation", constraintsData.size());
            }

            // The issuance service resolves each requested ID to its active CredentialDefinition and sets
            // that definition's type, profile, validated claims, and format on the generated credential
            try {
                CredentialIssuanceService.GeneratedCredentialBatch batch = issuanceService.generateCredentialBatch(
                        credentialRequest,
                        customClaims,
                        constraintsData
                );
                credentials = batch.containers();
                issuedRecords = batch.issuedCredentials();
            } catch (CredentialIssuanceException e) {
                // At least one credential could not be issued: deliver none and tell the holder (DCP 1.0.1 §6.5.1)
                boolean rejected = deliveryService.rejectCredentialRequest(requestId, e.getMessage());
                throw new IllegalStateException(rejected
                        ? "Credential issuance failed, request rejected: " + e.getMessage()
                        : "Credential issuance failed and the rejection could not be delivered: " + e.getMessage(), e);
            }

            if (credentials.isEmpty()) {
                throw new IllegalStateException("Failed to generate credentials for the requested types");
            }
        }

        boolean success = deliveryService.deliverCredentials(requestId, credentials);

        if (!success) {
            throw new IllegalStateException("Failed to deliver credentials to holder");
        }

        if (!issuedRecords.isEmpty()) {
            issuedCredentialRepository.saveAll(issuedRecords);
        }

        List<String> credentialTypes = credentials.stream()
                .map(CredentialMessage.CredentialContainer::getCredentialType)
                .toList();
        auditPublisher.publishEvent(
                credentialRequest.getParticipantContextId(),
                DcpAuditEventType.CREDENTIAL_APPROVED,
                "Credential request approved and delivered: " + requestId,
                ISSUER_SOURCE,
                credentialRequest.getHolderDid(), null,
                credentialTypes,
                requestId,
                Map.of("requestId", requestId, "credentialsCount", credentials.size(), "credentialTypes", credentialTypes));

        return new IssuerService.ApprovalResult(
                true,
                credentials.size(),
                credentialTypes
        );
    }

    /**
     * Reject a credential request with a reason.
     *
     * @param requestId The issuer PID identifier
     * @param rejectionReason The reason for rejection
     * @return true if successful
     * @throws NoSuchElementException if the request does not exist
     * @throws IllegalArgumentException if the request ID or rejection reason is invalid
     */
    public boolean rejectCredentialRequest(String requestId, String rejectionReason) {
        if (requestId == null || requestId.isBlank()) {
            throw new IllegalArgumentException("requestId is required");
        }

        if (rejectionReason == null || rejectionReason.isBlank()) {
            throw new IllegalArgumentException("rejectionReason is required");
        }

        requestRepository.findByParticipantContextIdAndIssuerPid(issuerIdentity.participant().id(), requestId)
                .orElseThrow(() -> new NoSuchElementException("Credential request not found: " + requestId));

        return deliveryService.rejectCredentialRequest(requestId, rejectionReason);
    }

    /**
     * Revoke the credential that holds a status list entry: sets the entry's status bit and re-signs the list.
     * Revocation is not reversible; revoking an entry twice changes nothing and emits no second audit event.
     *
     * @param statusListId the status list ID, the last path segment of the credential's {@code statusListCredential}
     * @param index the credential's {@code statusListIndex}
     * @return true when the entry was revoked by this call, false when it was already revoked
     * @throws java.util.NoSuchElementException if the status list does not exist
     * @throws IllegalArgumentException if the index has not been allocated
     */
    public boolean revokeStatusEntry(String statusListId, int index) {
        String participantContextId = issuerIdentity.participant().id();
        boolean revoked = statusListService.revoke(participantContextId, statusListId, index);
        if (revoked) {
            issuedCredentialRepository
                    .findByParticipantContextIdAndStatusListIdAndStatusListIndex(
                            participantContextId, statusListId, index)
                    .ifPresent(record -> {
                        record.markRevoked(Instant.now());
                        issuedCredentialRepository.save(record);
                    });
            auditPublisher.publishEvent(
                    participantContextId,
                    DcpAuditEventType.CREDENTIAL_REVOKED,
                    "Credential revoked: status list " + statusListId + ", index " + index,
                    ISSUER_SOURCE,
                    null, null, null, null,
                    Map.of("statusListId", statusListId, "statusListIndex", index));
        }
        return revoked;
    }

    /**
     * Convert provided credential data maps to CredentialContainer objects.
     *
     * @param credentialsData List of maps containing credential data
     * @return List of CredentialContainer objects
     */
    private List<CredentialMessage.CredentialContainer> convertToCredentialContainers(
            List<Map<String, Object>> credentialsData) {

        List<CredentialMessage.CredentialContainer> credentials = new java.util.ArrayList<>();

        for (Map<String, Object> credData : credentialsData) {
            String credentialType = (String) credData.get("credentialType");
            Object payload = credData.get("payload");
            String format = (String) credData.get("format");

            if (credentialType == null || payload == null || format == null) {
                throw new IllegalArgumentException(
                        "Each credential must have credentialType, payload, and format");
            }

            CredentialMessage.CredentialContainer container =
                    CredentialMessage.CredentialContainer.Builder.newInstance()
                            .credentialType(credentialType)
                            .payload(payload)
                            .format(format)
                            .build();
            credentials.add(container);
        }

        return credentials;
    }

}
