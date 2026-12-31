package it.eng.dcp.holder.rest.api;

import it.eng.dcp.common.model.CredentialStatus;
import it.eng.dcp.common.model.DidDocument;
import it.eng.dcp.common.model.IssuerMetadata;
import it.eng.dcp.common.participant.ParticipantContext;
import it.eng.dcp.common.participant.RequestParticipantContext;
import it.eng.dcp.common.service.did.DidDocumentService;
import it.eng.dcp.holder.rest.dto.CreateCredentialRequestPayload;
import it.eng.dcp.holder.rest.dto.CredentialRequestStatusResponse;
import it.eng.dcp.holder.rest.dto.DcpErrorResponse;
import it.eng.dcp.holder.rest.dto.HolderCredentialDetailResponse;
import it.eng.dcp.holder.rest.dto.HolderCredentialResponse;
import it.eng.dcp.holder.rest.dto.KeyRotationResponse;
import it.eng.dcp.holder.rest.dto.SigningKeyResponse;
import it.eng.dcp.holder.rest.dto.TrustedIssuerResponse;
import it.eng.dcp.holder.service.HolderAdminService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;

/**
 * Consolidated REST API controller for tenant-scoped DCP holder administration operations.
 *
 * <p>Provides endpoints under {@code /api/v1/dcp} for trusted issuer discovery, issuer metadata lookup,
 * credential issuance requests, request status tracking, wallet inspection, DID document viewing,
 * and signing key lifecycle management.
 */
@RestController
@RequestMapping(path = "/api/v1/dcp", produces = MediaType.APPLICATION_JSON_VALUE)
@Slf4j
public class DCPAPIController {

    private final HolderAdminService holderAdminService;
    private final DidDocumentService didDocumentService;
    private final RequestParticipantContext requestParticipantContext;

    /**
     * Creates a new {@link DCPAPIController}.
     *
     * @param holderAdminService        tenant-scoped holder administration service
     * @param didDocumentService        service providing participant DID documents
     * @param requestParticipantContext resolves the participant context for administration requests
     */
    public DCPAPIController(HolderAdminService holderAdminService,
                            DidDocumentService didDocumentService,
                            RequestParticipantContext requestParticipantContext) {
        this.holderAdminService = holderAdminService;
        this.didDocumentService = didDocumentService;
        this.requestParticipantContext = requestParticipantContext;
    }

    /**
     * Lists all trusted credential issuers configured for the holder.
     *
     * @param request   the inbound HTTP request
     * @param principal the authenticated administration principal
     * @return list of configured trusted issuers
     */
    @GetMapping("/trusted-issuers")
    public ResponseEntity<List<TrustedIssuerResponse>> listTrustedIssuers(HttpServletRequest request,
                                                                          Principal principal) {
        requestParticipantContext.requireForAdmin(request, principal);
        return ResponseEntity.ok(holderAdminService.listTrustedIssuers());
    }

    /**
     * Fetches issuer metadata from the requested trusted issuer or the configured default issuer.
     *
     * @param issuerDid optional trusted issuer DID override
     * @param request   the inbound HTTP request
     * @param principal the authenticated administration principal
     * @return the issuer metadata or a structured error response
     */
    @GetMapping("/issuer-metadata")
    public ResponseEntity<?> getIssuerMetadata(@RequestParam(required = false) String issuerDid,
                                               HttpServletRequest request,
                                               Principal principal) {
        ParticipantContext participant = requestParticipantContext.requireForAdmin(request, principal);
        try {
            IssuerMetadata issuerMetadata = holderAdminService.getIssuerMetadata(issuerDid, participant);
            return ResponseEntity.ok(issuerMetadata);
        } catch (IllegalArgumentException e) {
            log.warn("Invalid issuer metadata request: {}", e.getMessage());
            return ResponseEntity.badRequest().body(new DcpErrorResponse("BAD_REQUEST", e.getMessage()));
        } catch (SecurityException e) {
            log.warn("Untrusted issuer metadata request: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new DcpErrorResponse("UNTRUSTED_ISSUER", e.getMessage()));
        } catch (Exception e) {
            log.error("Failed to fetch issuer metadata: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(new DcpErrorResponse("UPSTREAM_ERROR", "Failed to fetch issuer metadata: " + e.getMessage()));
        }
    }

    /**
     * Submits a credential issuance request for the authenticated participant.
     *
     * @param payload   the credential request payload containing credential IDs and optional issuer DID
     * @param request   the inbound HTTP request
     * @param principal the authenticated administration principal
     * @return {@code 201 Created} with the persisted request status record, or a structured error response
     */
    @PostMapping(value = "/credentials/request", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> requestCredentials(@RequestBody CreateCredentialRequestPayload payload,
                                                HttpServletRequest request,
                                                Principal principal) {
        ParticipantContext participant = requestParticipantContext.requireForAdmin(request, principal);
        try {
            CredentialRequestStatusResponse created = holderAdminService.requestCredentials(payload, participant);
            return ResponseEntity.status(HttpStatus.CREATED)
                    .header(HttpHeaders.LOCATION, "/api/v1/dcp/requests/" + created.id())
                    .body(created);
        } catch (IllegalArgumentException e) {
            log.warn("Invalid credential request: {}", e.getMessage());
            return ResponseEntity.badRequest().body(new DcpErrorResponse("BAD_REQUEST", e.getMessage()));
        } catch (SecurityException e) {
            log.warn("Untrusted issuer in credential request: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new DcpErrorResponse("UNTRUSTED_ISSUER", e.getMessage()));
        } catch (Exception e) {
            log.error("Failed to request credentials: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(new DcpErrorResponse("UPSTREAM_ERROR", "Failed to request credentials: " + e.getMessage()));
        }
    }

    /**
     * Lists credential requests belonging to the authenticated participant.
     *
     * @param status    optional status filter
     * @param request   the inbound HTTP request
     * @param principal the authenticated administration principal
     * @return list of credential request status records
     */
    @GetMapping("/requests")
    public ResponseEntity<List<CredentialRequestStatusResponse>> listRequests(
            @RequestParam(required = false) CredentialStatus status,
            HttpServletRequest request,
            Principal principal) {
        ParticipantContext participant = requestParticipantContext.requireForAdmin(request, principal);
        return ResponseEntity.ok(holderAdminService.listRequests(status, participant));
    }

    /**
     * Retrieves a single credential request scoped to the authenticated participant.
     *
     * @param id        the status record identifier
     * @param request   the inbound HTTP request
     * @param principal the authenticated administration principal
     * @return the credential request status record, or {@code 404 Not Found}
     */
    @GetMapping("/requests/{id}")
    public ResponseEntity<?> getRequest(@PathVariable String id,
                                        HttpServletRequest request,
                                        Principal principal) {
        ParticipantContext participant = requestParticipantContext.requireForAdmin(request, principal);
        return holderAdminService.getRequest(id, participant)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(new DcpErrorResponse("NOT_FOUND", "Credential request not found: " + id)));
    }

    /**
     * Polls the issuer for the latest status of a credential request belonging to the authenticated participant.
     *
     * @param id        the status record identifier
     * @param request   the inbound HTTP request
     * @param principal the authenticated administration principal
     * @return the updated credential request status record, {@code 404 Not Found}, or an upstream error response
     */
    @PostMapping("/requests/{id}/refresh")
    public ResponseEntity<?> refreshRequestStatus(@PathVariable String id,
                                                  HttpServletRequest request,
                                                  Principal principal) {
        ParticipantContext participant = requestParticipantContext.requireForAdmin(request, principal);
        try {
            return holderAdminService.refreshRequestStatus(id, participant)
                    .<ResponseEntity<?>>map(ResponseEntity::ok)
                    .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                            .body(new DcpErrorResponse("NOT_FOUND", "Credential request not found: " + id)));
        } catch (Exception e) {
            log.error("Failed to refresh credential request {}: {}", id, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(new DcpErrorResponse("UPSTREAM_ERROR",
                            "Failed to refresh credential request status: " + e.getMessage()));
        }
    }

    /**
     * Lists verifiable credentials stored in the authenticated participant's wallet.
     *
     * @param credentialType  optional credential type filter
     * @param checkRevocation whether to perform a live revocation status check for each credential
     * @param request         the inbound HTTP request
     * @param principal       the authenticated administration principal
     * @return list of wallet credential summaries
     */
    @GetMapping("/credentials")
    public ResponseEntity<List<HolderCredentialResponse>> listCredentials(
            @RequestParam(required = false) String credentialType,
            @RequestParam(defaultValue = "false") boolean checkRevocation,
            HttpServletRequest request,
            Principal principal) {
        ParticipantContext participant = requestParticipantContext.requireForAdmin(request, principal);
        return ResponseEntity.ok(holderAdminService.listCredentials(credentialType, checkRevocation, participant));
    }

    /**
     * Retrieves detailed information for a single verifiable credential in the authenticated participant's wallet.
     *
     * @param id              the wallet credential identifier
     * @param checkRevocation whether to perform a live revocation status check
     * @param request         the inbound HTTP request
     * @param principal       the authenticated administration principal
     * @return the credential detail DTO, or {@code 404 Not Found}
     */
    @GetMapping("/credentials/{id}")
    public ResponseEntity<?> getCredentialDetail(@PathVariable String id,
                                                 @RequestParam(defaultValue = "true") boolean checkRevocation,
                                                 HttpServletRequest request,
                                                 Principal principal) {
        ParticipantContext participant = requestParticipantContext.requireForAdmin(request, principal);
        return holderAdminService.getCredentialDetail(id, checkRevocation, participant)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(new DcpErrorResponse("NOT_FOUND", "Verifiable credential not found: " + id)));
    }

    /**
     * Returns the DID document of the authenticated participant.
     *
     * @param request   the inbound HTTP request
     * @param principal the authenticated administration principal
     * @return the participant's DID document
     */
    @GetMapping("/did")
    public ResponseEntity<DidDocument> getDidDocument(HttpServletRequest request, Principal principal) {
        ParticipantContext participant = requestParticipantContext.requireForAdmin(request, principal);
        return ResponseEntity.ok(didDocumentService.provideDidDocument(participant));
    }

    /**
     * Lists signing keys belonging to the authenticated participant.
     *
     * @param request   the inbound HTTP request
     * @param principal the authenticated administration principal
     * @return list of signing key metadata records
     */
    @GetMapping("/keys")
    public ResponseEntity<List<SigningKeyResponse>> listSigningKeys(HttpServletRequest request, Principal principal) {
        ParticipantContext participant = requestParticipantContext.requireForAdmin(request, principal);
        return ResponseEntity.ok(holderAdminService.listSigningKeys(participant));
    }

    /**
     * Rotates the signing key for the authenticated participant.
     *
     * @param request   the inbound HTTP request
     * @param principal the authenticated administration principal
     * @return key rotation confirmation containing the new active alias
     */
    @PostMapping("/keys/rotate")
    public ResponseEntity<KeyRotationResponse> rotateSigningKey(HttpServletRequest request, Principal principal) {
        ParticipantContext participant = requestParticipantContext.requireForAdmin(request, principal);
        return ResponseEntity.ok(holderAdminService.rotateSigningKey(participant));
    }
}

