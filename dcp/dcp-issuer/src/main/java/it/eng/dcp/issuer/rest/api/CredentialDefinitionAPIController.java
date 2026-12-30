package it.eng.dcp.issuer.rest.api;

import it.eng.dcp.issuer.model.ClaimRule;
import it.eng.dcp.issuer.model.CredentialDefinition;
import it.eng.dcp.issuer.model.CredentialDefinitionStatus;
import it.eng.dcp.issuer.model.IssuedCredential;
import it.eng.dcp.issuer.service.CredentialDefinitionConflictException;
import it.eng.dcp.issuer.service.CredentialDefinitionService;
import jakarta.validation.ValidationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;

/**
 * Administrative REST API for managing Issuer {@link CredentialDefinition}s (CRUD, lifecycle transitions,
 * protocol options, and issued credential inspection).
 */
@RestController
@RequestMapping(path = "/api/issuer/credentials", produces = MediaType.APPLICATION_JSON_VALUE)
@Slf4j
public class CredentialDefinitionAPIController {

    private final CredentialDefinitionService credentialDefinitionService;

    /**
     * Creates the controller.
     *
     * @param credentialDefinitionService service managing credential definitions
     */
    public CredentialDefinitionAPIController(CredentialDefinitionService credentialDefinitionService) {
        this.credentialDefinitionService = credentialDefinitionService;
    }

    /**
     * Lists credential definitions for the issuer, optionally filtered by lifecycle status.
     *
     * @param status optional status filter ({@code DRAFT}, {@code ACTIVE}, {@code REVOKED})
     * @return 200 with definitions ordered newest first, or 400 when status is invalid
     */
    @GetMapping
    public ResponseEntity<?> listCredentialDefinitions(
            @RequestParam(name = "status", required = false) String status) {
        Optional<CredentialDefinitionStatus> statusFilter;
        if (status == null || status.isBlank()) {
            statusFilter = Optional.empty();
        } else {
            try {
                statusFilter = Optional.of(
                        CredentialDefinitionStatus.valueOf(status.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ex) {
                return validationError(HttpStatus.BAD_REQUEST,
                        "Invalid status filter '" + status + "'. Allowed values: DRAFT, ACTIVE, REVOKED");
            }
        }
        List<CredentialDefinitionResponse> response = credentialDefinitionService.list(statusFilter).stream()
                .map(CredentialDefinitionResponse::from)
                .toList();
        return ResponseEntity.ok(response);
    }

    /**
     * Returns supported protocol profiles, default profile, and supported DID binding methods.
     *
     * @return 200 with supported options
     */
    @GetMapping(path = "/options")
    public ResponseEntity<CredentialOptionsResponse> getCredentialDefinitionOptions() {
        return ResponseEntity.ok(CredentialOptionsResponse.from(credentialDefinitionService.getOptions()));
    }

    /**
     * Returns full details and computed guard metadata for a single credential definition.
     *
     * @param id the credential definition ID
     * @return 200 with the definition, or 404 when not found
     */
    @GetMapping(path = "/{id}")
    public ResponseEntity<?> getCredentialDefinitionById(@PathVariable String id) {
        try {
            return ResponseEntity.ok(CredentialDefinitionResponse.from(credentialDefinitionService.get(id)));
        } catch (NoSuchElementException ex) {
            return validationError(HttpStatus.NOT_FOUND, ex.getMessage());
        }
    }

    /**
     * Lists issued credential ledger entries for a given credential definition ordered newest first.
     *
     * @param id the credential definition ID
     * @return 200 with issued credential records, or 404 when the definition does not exist
     */
    @GetMapping(path = "/{id}/issued")
    public ResponseEntity<?> listIssuedCredentialsForDefinition(@PathVariable String id) {
        try {
            List<IssuedCredentialResponse> response = credentialDefinitionService.listIssuedCredentials(id).stream()
                    .map(IssuedCredentialResponse::from)
                    .toList();
            return ResponseEntity.ok(response);
        } catch (NoSuchElementException ex) {
            return validationError(HttpStatus.NOT_FOUND, ex.getMessage());
        }
    }

    /**
     * Creates a new credential definition in {@code DRAFT} status.
     *
     * @param request the creation payload
     * @return 201 Created with Location header, 400 on validation error, or 409 on duplicate ID
     */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> createCredentialDefinition(
            @RequestBody CreateCredentialDefinitionRequest request) {
        if (request == null) {
            return validationError(HttpStatus.BAD_REQUEST, "Request body is required");
        }
        try {
            List<ClaimRule> rules = toClaimRules(request.claimRules());
            CredentialDefinitionService.CreateCommand command = new CredentialDefinitionService.CreateCommand(
                    request.id(),
                    request.credentialType(),
                    request.credentialSchema(),
                    request.offerReason(),
                    request.bindingMethods(),
                    request.profile(),
                    request.issuancePolicy(),
                    request.defaultClaims(),
                    rules);
            CredentialDefinitionResponse created =
                    CredentialDefinitionResponse.from(credentialDefinitionService.create(command));
            URI location = URI.create("/api/issuer/credentials/"
                    + URLEncoder.encode(created.id(), StandardCharsets.UTF_8));
            return ResponseEntity.created(location).body(created);
        } catch (ValidationException | IllegalArgumentException ex) {
            return validationError(HttpStatus.BAD_REQUEST, ex.getMessage());
        } catch (CredentialDefinitionConflictException ex) {
            return validationError(HttpStatus.CONFLICT, ex.getMessage());
        }
    }

    /**
     * Updates an editable {@code DRAFT} credential definition that has never been issued and has no open requests.
     *
     * @param id the credential definition ID
     * @param request the update payload
     * @return 200 OK, 400 on validation error, 404 when missing, or 409 when not editable
     */
    @PutMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> updateCredentialDefinition(
            @PathVariable String id,
            @RequestBody UpdateCredentialDefinitionRequest request) {
        if (request == null) {
            return validationError(HttpStatus.BAD_REQUEST, "Request body is required");
        }
        try {
            List<ClaimRule> rules = toClaimRules(request.claimRules());
            CredentialDefinitionService.UpdateCommand command = new CredentialDefinitionService.UpdateCommand(
                    request.credentialType(),
                    request.credentialSchema(),
                    request.offerReason(),
                    request.bindingMethods(),
                    request.profile(),
                    request.issuancePolicy(),
                    request.defaultClaims(),
                    rules);
            CredentialDefinitionResponse updated =
                    CredentialDefinitionResponse.from(credentialDefinitionService.update(id, command));
            return ResponseEntity.ok(updated);
        } catch (ValidationException | IllegalArgumentException ex) {
            return validationError(HttpStatus.BAD_REQUEST, ex.getMessage());
        } catch (NoSuchElementException ex) {
            return validationError(HttpStatus.NOT_FOUND, ex.getMessage());
        } catch (CredentialDefinitionConflictException ex) {
            return validationError(HttpStatus.CONFLICT, ex.getMessage());
        }
    }

    /**
     * Activates a {@code DRAFT} credential definition so it is published in issuer metadata.
     *
     * @param id the credential definition ID
     * @return 200 OK, 404 when missing, or 409 when permanently revoked
     */
    @PostMapping(path = "/{id}/activate")
    public ResponseEntity<?> activateCredentialDefinition(@PathVariable String id) {
        try {
            return ResponseEntity.ok(CredentialDefinitionResponse.from(credentialDefinitionService.activate(id)));
        } catch (NoSuchElementException ex) {
            return validationError(HttpStatus.NOT_FOUND, ex.getMessage());
        } catch (CredentialDefinitionConflictException ex) {
            return validationError(HttpStatus.CONFLICT, ex.getMessage());
        }
    }

    /**
     * Deactivates an {@code ACTIVE} credential definition back to {@code DRAFT}, removing it from issuer metadata.
     *
     * @param id the credential definition ID
     * @return 200 OK, 404 when missing, or 409 when permanently revoked
     */
    @PostMapping(path = "/{id}/deactivate")
    public ResponseEntity<?> deactivateCredentialDefinition(@PathVariable String id) {
        try {
            return ResponseEntity.ok(CredentialDefinitionResponse.from(credentialDefinitionService.deactivate(id)));
        } catch (NoSuchElementException ex) {
            return validationError(HttpStatus.NOT_FOUND, ex.getMessage());
        } catch (CredentialDefinitionConflictException ex) {
            return validationError(HttpStatus.CONFLICT, ex.getMessage());
        }
    }

    /**
     * Hard-deletes an unissued credential definition ({@code 204 No Content}), or cascade-revokes all issued
     * credentials and marks the definition {@code REVOKED} ({@code 200 OK} with summary).
     *
     * @param id the credential definition ID
     * @return 204 on hard delete, 200 on cascade revoke, 404 when missing, or 409 when open requests exist
     */
    @DeleteMapping(path = "/{id}")
    public ResponseEntity<?> deleteOrRevokeCredentialDefinition(@PathVariable String id) {
        try {
            CredentialDefinitionService.DeleteResult result = credentialDefinitionService.deleteOrRevoke(id);
            if (result.outcome() == CredentialDefinitionService.DeleteOutcome.HARD_DELETED) {
                return ResponseEntity.noContent().build();
            }
            return ResponseEntity.ok(new DeleteCredentialDefinitionResponse(
                    result.outcome().name(), result.revokedCount()));
        } catch (NoSuchElementException ex) {
            return validationError(HttpStatus.NOT_FOUND, ex.getMessage());
        } catch (CredentialDefinitionConflictException ex) {
            return validationError(HttpStatus.CONFLICT, ex.getMessage());
        }
    }

    private static List<ClaimRule> toClaimRules(List<ClaimRuleDto> dtos) {
        if (dtos == null) {
            return List.of();
        }
        return dtos.stream().map(ClaimRuleDto::toModel).toList();
    }

    private static ResponseEntity<DcpValidationErrorResponse> validationError(HttpStatus status, String detail) {
        return ResponseEntity.status(status).body(DcpValidationErrorResponse.of(status, detail));
    }

    /**
     * Request/response DTO for a single hybrid claim validation rule.
     *
     * @param name claim key name
     * @param required whether the claim is required at issuance
     * @param overridable whether approval-time customClaims may override a default value
     * @param allowedValues optional enum of permitted values
     * @param pattern optional regular expression pattern
     */
    public record ClaimRuleDto(
            String name,
            boolean required,
            boolean overridable,
            List<String> allowedValues,
            String pattern) {

        /**
         * Converts this DTO into a validated domain {@link ClaimRule}.
         *
         * @return the domain claim rule
         */
        public ClaimRule toModel() {
            return new ClaimRule(name, required, overridable, allowedValues, pattern);
        }

        /**
         * Creates a DTO from a domain {@link ClaimRule}.
         *
         * @param rule the domain claim rule
         * @return the DTO
         */
        public static ClaimRuleDto from(ClaimRule rule) {
            return new ClaimRuleDto(
                    rule.name(), rule.required(), rule.overridable(), rule.allowedValues(), rule.pattern());
        }
    }

    /**
     * Request payload for {@code POST /api/issuer/credentials}.
     *
     * @param id optional explicit credential definition ID
     * @param credentialType Verifiable Credential type
     * @param credentialSchema schema URI
     * @param offerReason offer reason
     * @param bindingMethods supported DID binding methods
     * @param profile DCP profile alias
     * @param issuancePolicy optional ODRL/PE issuance policy
     * @param defaultClaims optional default subject claims
     * @param claimRules optional hybrid claim rules
     */
    public record CreateCredentialDefinitionRequest(
            String id,
            String credentialType,
            String credentialSchema,
            String offerReason,
            List<String> bindingMethods,
            String profile,
            Map<String, Object> issuancePolicy,
            Map<String, Object> defaultClaims,
            List<ClaimRuleDto> claimRules) {
    }

    /**
     * Request payload for {@code PUT /api/issuer/credentials/{id}}.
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
    public record UpdateCredentialDefinitionRequest(
            String credentialType,
            String credentialSchema,
            String offerReason,
            List<String> bindingMethods,
            String profile,
            Map<String, Object> issuancePolicy,
            Map<String, Object> defaultClaims,
            List<ClaimRuleDto> claimRules) {
    }

    /**
     * Response DTO representing a {@link CredentialDefinition} with computed guard metadata.
     *
     * @param id credential definition ID
     * @param credentialType Verifiable Credential type
     * @param credentialSchema schema URI
     * @param offerReason offer reason
     * @param bindingMethods supported DID binding methods
     * @param profile DCP profile alias
     * @param issuancePolicy optional issuance policy
     * @param defaultClaims default subject claims
     * @param claimRules hybrid claim rules
     * @param status lifecycle status ({@code DRAFT}, {@code ACTIVE}, {@code REVOKED})
     * @param createdAt creation timestamp
     * @param updatedAt last update timestamp
     * @param activatedAt activation timestamp
     * @param revokedAt revocation timestamp
     * @param issuedCount total credentials issued from this definition
     * @param activeIssuedCount non-revoked issued credentials
     * @param revokedIssuedCount revoked issued credentials
     * @param pendingRequestCount open credential requests referencing this definition
     * @param editable whether this definition can currently be updated
     * @param nonEditableReason human-readable reason when not editable
     * @param deleteAction whether delete will hard-delete or cascade-revoke
     */
    public record CredentialDefinitionResponse(
            String id,
            String credentialType,
            String credentialSchema,
            String offerReason,
            List<String> bindingMethods,
            String profile,
            Map<String, Object> issuancePolicy,
            Map<String, Object> defaultClaims,
            List<ClaimRuleDto> claimRules,
            String status,
            Instant createdAt,
            Instant updatedAt,
            Instant activatedAt,
            Instant revokedAt,
            long issuedCount,
            long activeIssuedCount,
            long revokedIssuedCount,
            long pendingRequestCount,
            boolean editable,
            String nonEditableReason,
            String deleteAction) {

        /**
         * Maps a service {@link CredentialDefinitionService.CredentialDefinitionView} to an API response DTO.
         *
         * @param view the service view
         * @return the API response DTO
         */
        public static CredentialDefinitionResponse from(CredentialDefinitionService.CredentialDefinitionView view) {
            CredentialDefinition def = view.definition();
            return new CredentialDefinitionResponse(
                    def.getId(),
                    def.getCredentialType(),
                    def.getCredentialSchema(),
                    def.getOfferReason(),
                    def.getBindingMethods(),
                    def.getProfile(),
                    def.getIssuancePolicy(),
                    def.getDefaultClaims(),
                    def.getClaimRules().stream().map(ClaimRuleDto::from).toList(),
                    def.getStatus().name(),
                    def.getCreatedAt(),
                    def.getUpdatedAt(),
                    def.getActivatedAt(),
                    def.getRevokedAt(),
                    view.issuedCount(),
                    view.activeIssuedCount(),
                    view.revokedIssuedCount(),
                    view.pendingRequestCount(),
                    view.editable(),
                    view.nonEditableReason(),
                    view.deleteAction().name());
        }
    }

    /**
     * Response DTO for {@code GET /api/issuer/credentials/options}.
     *
     * @param profiles supported DCP profile spec aliases
     * @param defaultProfile recommended default profile alias
     * @param bindingMethods supported DID binding methods
     */
    public record CredentialOptionsResponse(
            List<String> profiles,
            String defaultProfile,
            List<String> bindingMethods) {

        /**
         * Maps service options to an API response DTO.
         *
         * @param options the service options
         * @return the API response DTO
         */
        public static CredentialOptionsResponse from(CredentialDefinitionService.CredentialOptions options) {
            return new CredentialOptionsResponse(
                    options.profiles(), options.defaultProfile(), options.bindingMethods());
        }
    }

    /**
     * Response DTO for an issued credential ledger entry under {@code GET /api/issuer/credentials/{id}/issued}.
     *
     * @param id ledger entry ID
     * @param credentialDefinitionId source credential definition ID
     * @param credentialType Verifiable Credential type
     * @param requestId issuer request ID
     * @param holderDid holder DID
     * @param profile DCP profile alias
     * @param statusListId status list ID
     * @param statusListIndex allocated status list index
     * @param issuedClaims claims embedded in the credential subject
     * @param issuedAt issuance timestamp
     * @param revoked whether the credential is revoked
     * @param revokedAt revocation timestamp
     */
    public record IssuedCredentialResponse(
            String id,
            String credentialDefinitionId,
            String credentialType,
            String requestId,
            String holderDid,
            String profile,
            String statusListId,
            Integer statusListIndex,
            Map<String, Object> issuedClaims,
            Instant issuedAt,
            boolean revoked,
            Instant revokedAt) {

        /**
         * Maps a domain {@link IssuedCredential} to an API response DTO.
         *
         * @param record the domain ledger record
         * @return the API response DTO
         */
        public static IssuedCredentialResponse from(IssuedCredential record) {
            return new IssuedCredentialResponse(
                    record.getId(),
                    record.getCredentialDefinitionId(),
                    record.getCredentialType(),
                    record.getRequestId(),
                    record.getHolderDid(),
                    record.getProfile(),
                    record.getStatusListId(),
                    record.getStatusListIndex(),
                    record.getIssuedClaims(),
                    record.getIssuedAt(),
                    record.isRevoked(),
                    record.getRevokedAt());
        }
    }

    /**
     * Response DTO returned on {@code 200 OK} when {@code DELETE /api/issuer/credentials/{id}} performs
     * cascade revocation of issued credentials.
     *
     * @param action outcome action ({@code REVOKED})
     * @param revokedCount number of issued credential status entries newly revoked
     */
    public record DeleteCredentialDefinitionResponse(String action, int revokedCount) {
    }
}
