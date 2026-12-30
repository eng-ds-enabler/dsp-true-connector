package it.eng.dcp.issuer.service;

import it.eng.dcp.common.model.CredentialMessage;
import it.eng.dcp.common.model.CredentialRequest;
import it.eng.dcp.common.model.ProfileId;
import it.eng.dcp.issuer.config.IssuerProperties;
import it.eng.dcp.issuer.model.CredentialDefinition;
import it.eng.dcp.issuer.model.CredentialDefinitionStatus;
import it.eng.dcp.issuer.model.IssuedCredential;
import it.eng.dcp.issuer.repository.CredentialDefinitionRepository;
import it.eng.dcp.issuer.service.credential.DefinitionDrivenCredentialGenerator;
import it.eng.dcp.issuer.service.jwt.VcJwtGeneratorFactory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Service responsible for generating and issuing Verifiable Credentials from active MongoDB
 * {@link CredentialDefinition}s.
 */
@Service
@Slf4j
public class CredentialIssuanceService {

    private final IssuerProperties issuerProperties;
    private final IssuerIdentity issuerIdentity;
    private final StatusListService statusListService;
    private final CredentialDefinitionRepository credentialDefinitionRepository;
    private final DefinitionDrivenCredentialGenerator credentialGenerator;

    /**
     * Creates the credential issuance service.
     *
     * @param issuerProperties issuer configuration properties
     * @param issuerIdentity issuer participant identity and signing key access
     * @param statusListService status list allocation service
     * @param credentialDefinitionRepository MongoDB repository of credential definitions
     */
    @Autowired
    public CredentialIssuanceService(IssuerProperties issuerProperties,
                                     IssuerIdentity issuerIdentity,
                                     StatusListService statusListService,
                                     CredentialDefinitionRepository credentialDefinitionRepository) {
        this.issuerProperties = issuerProperties;
        this.issuerIdentity = issuerIdentity;
        this.statusListService = statusListService;
        this.credentialDefinitionRepository = credentialDefinitionRepository;
        this.credentialGenerator = new DefinitionDrivenCredentialGenerator(
                new VcJwtGeneratorFactory(issuerIdentity));
    }

    /**
     * Generates credentials for an approved credential request with default claims.
     *
     * @param request the credential request
     * @return list of credential containers ready for delivery
     */
    public List<CredentialMessage.CredentialContainer> generateCredentials(CredentialRequest request) {
        return generateCredentialBatch(request, null, null).containers();
    }

    /**
     * Generates credentials with custom claims and constraints.
     *
     * @param request the credential request containing requested credential definition IDs
     * @param customClaims optional operator-supplied claims at approval time
     * @param constraintsData optional constraints metadata
     * @return list of credential containers ready for delivery
     */
    public List<CredentialMessage.CredentialContainer> generateCredentials(
            CredentialRequest request,
            Map<String, Object> customClaims,
            List<Map<String, Object>> constraintsData) {
        return generateCredentialBatch(request, customClaims, constraintsData).containers();
    }

    /**
     * Generates signed Verifiable Credentials and their corresponding {@link IssuedCredential} ledger records.
     *
     * <p>All requested credential definition IDs and custom claims are validated before any status list entries
     * are allocated, so invalid operator inputs fail fast with {@link IllegalArgumentException} without leaving
     * orphaned status list indices.
     *
     * @param request the credential request containing requested credential definition IDs
     * @param customClaims optional operator-supplied claims at approval time
     * @param constraintsData optional constraints metadata
     * @return the generated credential containers and corresponding ledger records
     * @throws IllegalArgumentException if the request is invalid, references an unknown/inactive definition, or
     *         supplies custom claims violating a definition's {@link it.eng.dcp.issuer.model.ClaimRule}s
     * @throws CredentialIssuanceException if signing or status allocation fails for any credential in the batch
     */
    public GeneratedCredentialBatch generateCredentialBatch(
            CredentialRequest request,
            Map<String, Object> customClaims,
            List<Map<String, Object>> constraintsData) {

        if (request == null || request.getCredentialIds() == null || request.getCredentialIds().isEmpty()) {
            throw new IllegalArgumentException("Credential request must contain at least one credential ID");
        }

        String participantContextId = resolveParticipantContextId(request);

        // 1. Resolve every requested definition and validate all claims before allocating status list indices.
        List<PlannedIssuance> planned = new ArrayList<>(request.getCredentialIds().size());
        for (String credentialId : request.getCredentialIds()) {
            CredentialDefinition definition = credentialDefinitionRepository
                    .findByParticipantContextIdAndId(participantContextId, credentialId)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Credential '" + credentialId + "' is not supported by this issuer"));
            if (definition.getStatus() != CredentialDefinitionStatus.ACTIVE) {
                throw new IllegalArgumentException(
                        "Credential '" + credentialId + "' is not active (status: " + definition.getStatus() + ")");
            }
            Map<String, Object> effectiveClaims =
                    credentialGenerator.resolveAndValidateClaims(definition, customClaims);
            planned.add(new PlannedIssuance(definition, effectiveClaims));
        }

        log.info("Generating {} credential(s) for request {} (holder: {})",
                planned.size(), request.getIssuerPid(), request.getHolderPid());

        List<CredentialMessage.CredentialContainer> containers = new ArrayList<>(planned.size());
        List<IssuedCredential> issuedRecords = new ArrayList<>(planned.size());
        List<String> failedIds = new ArrayList<>();

        for (PlannedIssuance item : planned) {
            CredentialDefinition definition = item.definition();
            try {
                ProfileId profile = ProfileId.fromString(definition.getProfile());
                if (profile == null) {
                    throw new IllegalStateException("Unsupported credential profile: " + definition.getProfile());
                }

                StatusListService.StatusListEntry statusEntry = statusListService.allocateStatusEntry(
                        participantContextId,
                        issuerProperties.getConnectorDid(),
                        StatusListService.REVOCATION_PURPOSE,
                        profile);

                CredentialMessage.CredentialContainer container = credentialGenerator.generateCredential(
                        definition,
                        request.getHolderDid(),
                        item.effectiveClaims(),
                        statusEntry.statusListCredential(),
                        statusEntry.index());
                containers.add(container);

                IssuedCredential ledgerEntry = IssuedCredential.Builder.newInstance()
                        .participantContextId(participantContextId)
                        .credentialDefinitionId(definition.getId())
                        .credentialType(definition.getCredentialType())
                        .requestId(request.getIssuerPid())
                        .holderDid(request.getHolderDid())
                        .profile(definition.getProfile())
                        .statusListId(extractStatusListId(statusEntry.statusListCredential()))
                        .statusListIndex(statusEntry.index())
                        .issuedClaims(item.effectiveClaims())
                        .issuedAt(Instant.now())
                        .build();
                issuedRecords.add(ledgerEntry);

                log.debug("Generated credential '{}' of type '{}' for holder {}",
                        definition.getId(), definition.getCredentialType(), request.getHolderPid());
            } catch (Exception e) {
                log.error("Failed to generate credential '{}' for request {}: {}",
                        definition.getId(), request.getIssuerPid(), e.getMessage(), e);
                failedIds.add(definition.getId());
            }
        }

        if (!failedIds.isEmpty()) {
            throw new CredentialIssuanceException(
                    "Failed to issue credential(s) " + failedIds + " for request " + request.getIssuerPid(),
                    failedIds);
        }

        return new GeneratedCredentialBatch(List.copyOf(containers), List.copyOf(issuedRecords));
    }

    private String resolveParticipantContextId(CredentialRequest request) {
        if (request.getParticipantContextId() != null && !request.getParticipantContextId().isBlank()) {
            return request.getParticipantContextId();
        }
        return issuerIdentity.participantContextId();
    }

    private static String extractStatusListId(String statusListCredentialUrl) {
        if (statusListCredentialUrl == null || statusListCredentialUrl.isBlank()) {
            return null;
        }
        int lastSlash = statusListCredentialUrl.lastIndexOf('/');
        return lastSlash >= 0 && lastSlash < statusListCredentialUrl.length() - 1
                ? statusListCredentialUrl.substring(lastSlash + 1)
                : statusListCredentialUrl;
    }

    private record PlannedIssuance(CredentialDefinition definition, Map<String, Object> effectiveClaims) {
    }

    /**
     * Result of generating credentials for a request, pairing delivery containers with ledger entries.
     *
     * @param containers signed credential containers to deliver to the holder
     * @param issuedCredentials ledger records to persist upon successful delivery
     */
    public record GeneratedCredentialBatch(
            List<CredentialMessage.CredentialContainer> containers,
            List<IssuedCredential> issuedCredentials) {
    }
}
