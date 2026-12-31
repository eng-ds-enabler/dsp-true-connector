package it.eng.dcp.holder.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jwt.SignedJWT;
import it.eng.dcp.common.model.CredentialStatus;
import it.eng.dcp.common.model.IssuerMetadata;
import it.eng.dcp.common.model.KeyMetadata;
import it.eng.dcp.common.participant.ParticipantContext;
import it.eng.dcp.common.participant.ParticipantKeyProvider;
import it.eng.dcp.common.service.IssuerTrustService;
import it.eng.dcp.common.service.KeyMetadataService;
import it.eng.dcp.common.util.DidUrlConverter;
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
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Tenant-scoped administration service for managing DCP holder issuers, credential requests,
 * wallet credentials, and participant signing keys.
 */
@Service
@Slf4j
public class HolderAdminService {

    private static final String REVOCATION_NOT_CHECKED = "NOT_CHECKED";
    private static final String REVOCATION_VALID = "VALID";
    private static final String REVOCATION_REVOKED = "REVOKED";
    private static final String REVOCATION_UNAVAILABLE = "UNAVAILABLE";

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() { };

    private final IssuerTrustService issuerTrustService;
    private final CredentialIssuanceClient credentialIssuanceClient;
    private final CredentialStatusRepository credentialStatusRepository;
    private final VerifiableCredentialRepository verifiableCredentialRepository;
    private final RevocationService revocationService;
    private final KeyMetadataService keyMetadataService;
    private final ParticipantKeyProvider participantKeyProvider;
    private final ObjectMapper objectMapper;
    private final Duration keyGracePeriod;

    /**
     * Creates a new {@link HolderAdminService}.
     *
     * @param issuerTrustService             service providing trusted issuer mappings
     * @param credentialIssuanceClient       client for communicating with DCP issuers
     * @param credentialStatusRepository     repository for credential request status records
     * @param verifiableCredentialRepository repository for stored verifiable credentials
     * @param revocationService              service for live credential revocation checks
     * @param keyMetadataService             service for participant signing key metadata
     * @param participantKeyProvider         provider for participant signing key rotation
     * @param objectMapper                   JSON mapper for status and claim parsing
     * @param keyGracePeriod                 configured verification grace period for archived signing keys
     */
    public HolderAdminService(IssuerTrustService issuerTrustService,
                              CredentialIssuanceClient credentialIssuanceClient,
                              CredentialStatusRepository credentialStatusRepository,
                              VerifiableCredentialRepository verifiableCredentialRepository,
                              RevocationService revocationService,
                              KeyMetadataService keyMetadataService,
                              ParticipantKeyProvider participantKeyProvider,
                              ObjectMapper objectMapper,
                              @Value("${dcp.key-grace-period:PT24H}") Duration keyGracePeriod) {
        this.issuerTrustService = issuerTrustService;
        this.credentialIssuanceClient = credentialIssuanceClient;
        this.credentialStatusRepository = credentialStatusRepository;
        this.verifiableCredentialRepository = verifiableCredentialRepository;
        this.revocationService = revocationService;
        this.keyMetadataService = keyMetadataService;
        this.participantKeyProvider = participantKeyProvider;
        this.objectMapper = objectMapper;
        this.keyGracePeriod = keyGracePeriod != null ? keyGracePeriod : Duration.ofHours(24);
    }

    /**
     * Returns all trusted issuers configured for this holder, marking the default issuer when present.
     *
     * @return sorted list of trusted issuer DTOs with the default issuer listed first
     */
    public List<TrustedIssuerResponse> listTrustedIssuers() {
        Map<String, Set<String>> trustedByType = issuerTrustService.getAllTrustedIssuers();
        Map<String, Set<String>> typesByIssuer = new TreeMap<>();

        if (trustedByType != null) {
            for (Map.Entry<String, Set<String>> entry : trustedByType.entrySet()) {
                String credentialType = entry.getKey();
                if (entry.getValue() == null) {
                    continue;
                }
                for (String did : entry.getValue()) {
                    typesByIssuer.computeIfAbsent(did, ignored -> new TreeSet<>()).add(credentialType);
                }
            }
        }

        Optional<String> defaultIssuerOpt = credentialIssuanceClient.getDefaultIssuerDid();
        if (defaultIssuerOpt.isPresent()) {
            String defaultDid = defaultIssuerOpt.get();
            boolean alreadyPresent = typesByIssuer.keySet().stream()
                    .anyMatch(did -> DidUrlConverter.compareDids(did, defaultDid));
            if (!alreadyPresent) {
                typesByIssuer.put(defaultDid, new TreeSet<>());
            }
        }

        String defaultDid = defaultIssuerOpt.orElse(null);
        return typesByIssuer.entrySet().stream()
                .map(entry -> new TrustedIssuerResponse(
                        entry.getKey(),
                        List.copyOf(entry.getValue()),
                        defaultDid != null && DidUrlConverter.compareDids(entry.getKey(), defaultDid)))
                .sorted(Comparator.comparing(TrustedIssuerResponse::isDefault).reversed()
                        .thenComparing(TrustedIssuerResponse::issuerDid))
                .toList();
    }

    /**
     * Fetches issuer metadata for the requested trusted issuer or the configured default issuer.
     *
     * @param issuerDid   optional trusted issuer DID override
     * @param participant the participant authenticating the metadata request
     * @return the issuer's metadata
     */
    public IssuerMetadata getIssuerMetadata(String issuerDid, ParticipantContext participant) {
        String effectiveDid = credentialIssuanceClient.resolveTargetIssuerDid(issuerDid);
        return credentialIssuanceClient.getIssuerMetadataOf(effectiveDid, participant);
    }

    /**
     * Submits a credential issuance request for the given participant and persists a {@code PENDING} record.
     *
     * @param payload     the credential request payload containing credential IDs and optional issuer DID
     * @param participant the participant submitting the request
     * @return the persisted request status DTO
     */
    public CredentialRequestStatusResponse requestCredentials(CreateCredentialRequestPayload payload,
                                                              ParticipantContext participant) {
        if (payload == null || payload.credentialIds() == null || payload.credentialIds().isEmpty()) {
            throw new IllegalArgumentException("credentialIds must be a non-empty list");
        }
        CredentialStatusRecord saved = credentialIssuanceClient.submitCredentialRequest(
                payload.credentialIds(), payload.issuerDid(), participant);
        return toRequestStatusResponse(saved);
    }

    /**
     * Lists credential requests belonging to the given participant, optionally filtered by status.
     *
     * @param status      optional status filter
     * @param participant the participant whose requests are queried
     * @return list of request status DTOs ordered newest first
     */
    public List<CredentialRequestStatusResponse> listRequests(CredentialStatus status,
                                                              ParticipantContext participant) {
        List<CredentialStatusRecord> records = status != null
                ? credentialStatusRepository.findByParticipantContextIdAndStatusOrderByCreatedAtDesc(
                        participant.id(), status)
                : credentialStatusRepository.findByParticipantContextIdOrderByCreatedAtDesc(participant.id());
        return records.stream().map(this::toRequestStatusResponse).toList();
    }

    /**
     * Retrieves a single credential request scoped to the given participant.
     *
     * @param id          the status record identifier
     * @param participant the participant owning the record
     * @return the request status DTO, or empty if not found for this participant
     */
    public Optional<CredentialRequestStatusResponse> getRequest(String id, ParticipantContext participant) {
        return credentialStatusRepository.findByParticipantContextIdAndId(participant.id(), id)
                .map(this::toRequestStatusResponse);
    }

    /**
     * Polls the issuer's status endpoint for the specified request and updates the persisted record.
     *
     * @param id          the status record identifier
     * @param participant the participant owning the record
     * @return the updated request status DTO, or empty if not found for this participant
     */
    public Optional<CredentialRequestStatusResponse> refreshRequestStatus(String id, ParticipantContext participant) {
        Optional<CredentialStatusRecord> recordOpt =
                credentialStatusRepository.findByParticipantContextIdAndId(participant.id(), id);
        if (recordOpt.isEmpty()) {
            return Optional.empty();
        }

        CredentialStatusRecord existing = recordOpt.get();
        if (existing.getStatusUrl() == null || existing.getStatusUrl().isBlank()) {
            return Optional.of(toRequestStatusResponse(existing));
        }

        String audience = existing.getIssuerDid() != null && !existing.getIssuerDid().isBlank()
                ? existing.getIssuerDid()
                : credentialIssuanceClient.getDefaultIssuerDid().orElse(null);

        ResponseEntity<String> response = credentialIssuanceClient.getRequestStatus(
                existing.getStatusUrl(), audience, participant);

        CredentialStatus updatedStatus = existing.getStatus();
        String updatedIssuerPid = existing.getIssuerPid();
        String updatedRejectionReason = existing.getRejectionReason();
        String updatedDescription = existing.getStatusDescription();

        String body = response != null ? response.getBody() : null;
        if (body != null && !body.isBlank()) {
            try {
                JsonNode root = objectMapper.readTree(body);
                CredentialStatus parsedStatus = parseStatus(root.path("status").asText(null));
                if (parsedStatus != null) {
                    updatedStatus = parsedStatus;
                }
                if (root.hasNonNull("issuerPid")) {
                    updatedIssuerPid = root.get("issuerPid").asText();
                }
                String reason = firstNonBlank(
                        root.path("rejectionReason").asText(null),
                        root.path("reason").asText(null));
                if (reason != null) {
                    updatedRejectionReason = reason;
                }
                updatedDescription = deriveStatusDescription(
                        updatedStatus, existing.getSavedCount(), updatedRejectionReason, updatedDescription);
            } catch (Exception e) {
                log.warn("Failed to parse refreshed credential status payload for request {}: {}",
                        id, e.getMessage());
            }
        }

        CredentialStatusRecord updated = CredentialStatusRecord.Builder.newInstance()
                .id(existing.getId())
                .participantContextId(existing.getParticipantContextId())
                .requestId(existing.getRequestId())
                .issuerPid(updatedIssuerPid)
                .holderPid(existing.getHolderPid())
                .issuerDid(existing.getIssuerDid())
                .credentialIds(existing.getCredentialIds())
                .credentialTypes(existing.getCredentialTypes())
                .statusUrl(existing.getStatusUrl())
                .status(updatedStatus)
                .statusDescription(updatedDescription)
                .rejectionReason(updatedRejectionReason)
                .savedCount(existing.getSavedCount())
                .createdAt(existing.getCreatedAt())
                .updatedAt(Instant.now())
                .build();

        CredentialStatusRecord saved = credentialStatusRepository.save(updated);
        return Optional.of(toRequestStatusResponse(saved));
    }

    /**
     * Lists verifiable credentials stored in the wallet for the given participant.
     *
     * @param credentialType  optional credential type filter
     * @param checkRevocation whether to perform a live revocation status check for each credential
     * @param participant     the participant whose wallet is queried
     * @return list of wallet credential summary DTOs ordered newest first
     */
    public List<HolderCredentialResponse> listCredentials(String credentialType,
                                                          boolean checkRevocation,
                                                          ParticipantContext participant) {
        List<VerifiableCredential> credentials = credentialType != null && !credentialType.isBlank()
                ? verifiableCredentialRepository.findByParticipantContextIdAndCredentialTypeOrderByIssuanceDateDesc(
                        participant.id(), credentialType)
                : verifiableCredentialRepository.findByParticipantContextIdOrderByIssuanceDateDesc(participant.id());

        Instant now = Instant.now();
        return credentials.stream()
                .map(vc -> toCredentialResponse(vc, checkRevocation, now))
                .toList();
    }

    /**
     * Retrieves detailed information for a single wallet credential scoped to the given participant.
     *
     * @param id              the wallet credential identifier
     * @param checkRevocation whether to perform a live revocation status check
     * @param participant     the participant owning the credential
     * @return the credential detail DTO, or empty if not found for this participant
     */
    public Optional<HolderCredentialDetailResponse> getCredentialDetail(String id,
                                                                        boolean checkRevocation,
                                                                        ParticipantContext participant) {
        Instant now = Instant.now();
        return verifiableCredentialRepository.findByParticipantContextIdAndId(participant.id(), id)
                .map(vc -> toCredentialDetailResponse(vc, checkRevocation, now));
    }

    /**
     * Lists signing keys belonging to the given participant with grace-period status computed.
     *
     * @param participant the participant whose keys are listed
     * @return list of signing key DTOs ordered newest first
     */
    public List<SigningKeyResponse> listSigningKeys(ParticipantContext participant) {
        Instant now = Instant.now();
        return keyMetadataService.listKeys(participant.id()).stream()
                .map(meta -> toSigningKeyResponse(meta, now))
                .toList();
    }

    /**
     * Rotates the signing key for the given participant.
     *
     * @param participant the participant whose signing key is rotated
     * @return key rotation confirmation DTO containing the new alias
     */
    public KeyRotationResponse rotateSigningKey(ParticipantContext participant) {
        String newAlias = participantKeyProvider.rotate(participant);
        return new KeyRotationResponse(newAlias, Instant.now(), "Signing key rotated successfully");
    }

    private CredentialRequestStatusResponse toRequestStatusResponse(CredentialStatusRecord record) {
        return new CredentialRequestStatusResponse(
                record.getId(),
                record.getRequestId(),
                record.getHolderPid(),
                record.getIssuerPid(),
                record.getIssuerDid(),
                record.getCredentialIds(),
                record.getCredentialTypes(),
                record.getStatus(),
                record.getStatusDescription(),
                record.getRejectionReason(),
                record.getSavedCount(),
                record.getCreatedAt(),
                record.getUpdatedAt());
    }

    private HolderCredentialResponse toCredentialResponse(VerifiableCredential vc,
                                                          boolean checkRevocation,
                                                          Instant now) {
        boolean expired = vc.getExpirationDate() != null && vc.getExpirationDate().isBefore(now);
        RevocationResult rev = evaluateRevocation(vc, checkRevocation);
        return new HolderCredentialResponse(
                vc.getId(),
                vc.getCredentialType(),
                vc.getProfileId() != null ? vc.getProfileId().getSpecAlias() : null,
                vc.getIssuerDid(),
                vc.getHolderDid(),
                vc.getIssuanceDate(),
                vc.getExpirationDate(),
                expired,
                rev.revoked(),
                rev.status());
    }

    private HolderCredentialDetailResponse toCredentialDetailResponse(VerifiableCredential vc,
                                                                      boolean checkRevocation,
                                                                      Instant now) {
        boolean expired = vc.getExpirationDate() != null && vc.getExpirationDate().isBefore(now);
        RevocationResult rev = evaluateRevocation(vc, checkRevocation);
        return new HolderCredentialDetailResponse(
                vc.getId(),
                vc.getCredentialType(),
                vc.getProfileId() != null ? vc.getProfileId().getSpecAlias() : null,
                vc.getIssuerDid(),
                vc.getHolderDid(),
                vc.getIssuanceDate(),
                vc.getExpirationDate(),
                expired,
                rev.revoked(),
                rev.status(),
                extractClaims(vc),
                vc.getCredentialStatus());
    }

    private SigningKeyResponse toSigningKeyResponse(KeyMetadata meta, Instant now) {
        boolean withinGracePeriod = meta.isActive()
                || (meta.getArchivedAt() != null && meta.getArchivedAt().plus(keyGracePeriod).isAfter(now));
        return new SigningKeyResponse(
                meta.getId(),
                meta.getAlias(),
                meta.isActive(),
                meta.isArchived(),
                meta.getCreatedAt(),
                meta.getArchivedAt(),
                withinGracePeriod);
    }

    private RevocationResult evaluateRevocation(VerifiableCredential vc, boolean checkRevocation) {
        if (!checkRevocation) {
            return new RevocationResult(null, REVOCATION_NOT_CHECKED);
        }
        try {
            boolean revoked = revocationService.isRevoked(vc);
            return new RevocationResult(revoked, revoked ? REVOCATION_REVOKED : REVOCATION_VALID);
        } catch (Exception e) {
            log.warn("Revocation check unavailable for credential {}: {}", vc.getId(), e.getMessage());
            return new RevocationResult(null, REVOCATION_UNAVAILABLE);
        }
    }

    private Map<String, Object> extractClaims(VerifiableCredential vc) {
        JsonNode subjectNode = findCredentialSubject(vc.getCredential());
        if (subjectNode == null && vc.getJwtRepresentation() != null && !vc.getJwtRepresentation().isBlank()) {
            try {
                SignedJWT jwt = SignedJWT.parse(vc.getJwtRepresentation());
                JsonNode payloadNode = objectMapper.readTree(jwt.getPayload().toString());
                subjectNode = findCredentialSubject(payloadNode);
            } catch (Exception e) {
                log.debug("Could not decode JWT claims for credential {}: {}", vc.getId(), e.getMessage());
            }
        }
        if (subjectNode != null && subjectNode.isObject()) {
            return objectMapper.convertValue(subjectNode, MAP_TYPE);
        }
        return new LinkedHashMap<>();
    }

    private JsonNode findCredentialSubject(JsonNode root) {
        if (root == null || root.isMissingNode() || root.isNull()) {
            return null;
        }
        if (root.has("credentialSubject") && root.get("credentialSubject").isObject()) {
            return root.get("credentialSubject");
        }
        if (root.has("vc") && root.get("vc").has("credentialSubject")
                && root.get("vc").get("credentialSubject").isObject()) {
            return root.get("vc").get("credentialSubject");
        }
        return null;
    }

    private CredentialStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return CredentialStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private String deriveStatusDescription(CredentialStatus status,
                                           int savedCount,
                                           String rejectionReason,
                                           String fallback) {
        if (status == null) {
            return fallback;
        }
        return switch (status) {
            case PENDING -> "Awaiting issuer approval";
            case RECEIVED -> "Request received by issuer";
            case ISSUED -> savedCount > 0
                    ? "Approved — " + savedCount + " credential(s) issued and stored"
                    : "Approved by issuer";
            case REJECTED -> rejectionReason != null && !rejectionReason.isBlank()
                    ? rejectionReason
                    : "Rejected by issuer";
        };
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private record RevocationResult(Boolean revoked, String status) {
    }
}
