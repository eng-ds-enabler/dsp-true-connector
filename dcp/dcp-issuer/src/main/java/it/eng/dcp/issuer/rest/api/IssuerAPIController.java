package it.eng.dcp.issuer.rest.api;

import it.eng.dcp.common.audit.DcpAuditEvent;
import it.eng.dcp.common.audit.DcpAuditEventType;
import it.eng.dcp.common.model.CredentialRequest;
import it.eng.dcp.common.model.CredentialStatus;
import it.eng.dcp.common.model.IssuerMetadata;
import it.eng.dcp.common.response.DcpErrorResponse;
import it.eng.dcp.issuer.model.StatusList;
import it.eng.dcp.issuer.service.IssuerService;
import it.eng.dcp.issuer.service.api.IssuerAPIService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;

@RestController
@RequestMapping(path = "/api/issuer", produces = MediaType.APPLICATION_JSON_VALUE)
@Slf4j
public class IssuerAPIController {

    private final IssuerAPIService issuerAPIService;

    public IssuerAPIController(IssuerAPIService issuerAPIService) {
        this.issuerAPIService = issuerAPIService;
    }

    /**
     * Returns the authenticated administrator profile for UI login verification.
     *
     * @param authentication the authenticated Spring Security principal
     * @return 200 with username and sorted granted authorities
     */
    @GetMapping(path = "/auth/me")
    public ResponseEntity<AdminUserProfile> currentUser(Authentication authentication) {
        List<String> authorities = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .sorted()
                .toList();
        return ResponseEntity.ok(new AdminUserProfile(authentication.getName(), authorities));
    }

    /**
     * Authenticated administrator profile returned by {@code GET /api/issuer/auth/me}.
     *
     * @param username the authenticated username
     * @param authorities the sorted granted authority names
     */
    public record AdminUserProfile(String username, List<String> authorities) {
    }

    /**
     * Lists credential requests for administration, optionally filtered by status.
     *
     * @param status optional status filter ({@code PENDING}, {@code RECEIVED}, {@code ISSUED}, {@code REJECTED})
     * @return 200 with credential requests ordered newest first, or 400 when status is invalid
     */
    @GetMapping(path = "/requests")
    public ResponseEntity<?> listRequests(@RequestParam(name = "status", required = false) String status) {
        Optional<CredentialStatus> statusFilter;
        if (status == null || status.isBlank()) {
            statusFilter = Optional.empty();
        } else {
            try {
                statusFilter = Optional.of(CredentialStatus.valueOf(status.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                log.warn("Invalid credential request status filter: {}", status);
                return error(HttpStatus.BAD_REQUEST);
            }
        }
        List<CredentialRequestResponse> requests = issuerAPIService.listCredentialRequests(statusFilter).stream()
                .map(CredentialRequestResponse::from)
                .toList();
        return ResponseEntity.ok(requests);
    }

    /**
     * Returns full administrative details for a single credential request.
     *
     * @param requestId the issuerPid identifier of the credential request
     * @return 200 with the request details, or 404 when no matching request exists
     */
    @GetMapping(path = "/requests/{requestId}")
    public ResponseEntity<?> getRequestById(@PathVariable String requestId) {
        return issuerAPIService.getCredentialRequest(requestId)
                .map(CredentialRequestResponse::from)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> error(HttpStatus.NOT_FOUND));
    }

    /**
     * Administrative view of a credential request returned by {@code GET /api/issuer/requests} and
     * {@code GET /api/issuer/requests/{requestId}}.
     *
     * @param issuerPid Issuer-assigned request identifier
     * @param holderPid Holder-assigned correlation identifier
     * @param holderDid Decentralized Identifier of the requesting holder
     * @param credentialIds Requested credential object IDs
     * @param status Current lifecycle status of the request
     * @param rejectionReason Reason recorded if the request was rejected
     * @param createdAt Timestamp when the request was received
     */
    public record CredentialRequestResponse(
            String issuerPid,
            String holderPid,
            String holderDid,
            List<String> credentialIds,
            String status,
            String rejectionReason,
            Instant createdAt) {

        /**
         * Maps a persisted {@link CredentialRequest} to its administrative response DTO.
         *
         * @param request the persisted credential request
         * @return the administrative response DTO
         */
        public static CredentialRequestResponse from(CredentialRequest request) {
            return new CredentialRequestResponse(
                    request.getIssuerPid(),
                    request.getHolderPid(),
                    request.getHolderDid(),
                    request.getCredentialIds() != null ? List.copyOf(request.getCredentialIds()) : List.of(),
                    request.getStatus() != null ? request.getStatus().name() : null,
                    request.getRejectionReason(),
                    request.getCreatedAt());
        }
    }

    /**
     * Approve and issue credentials endpoint.
     *
     * @param requestId The credential request ID
     * @param requestBody Optional request body with customClaims, constraints, or credentials
     * @return ResponseEntity with approval result or error
     */
    @PostMapping(path = "/requests/{requestId}/approve")
    public ResponseEntity<?> approveRequest(
            @PathVariable String requestId,
            @RequestBody(required = false) Map<String, Object> requestBody) {

        try {
            Map<String, Object> customClaims = null;
            List<Map<String, Object>> constraints = null;
            List<Map<String, Object>> providedCredentials = null;

            if (requestBody != null) {
                customClaims = (Map<String, Object>) requestBody.get("customClaims");
                constraints = (List<Map<String, Object>>) requestBody.get("constraints");
                providedCredentials = (List<Map<String, Object>>) requestBody.get("credentials");
            }

            IssuerService.ApprovalResult result = issuerAPIService.approveAndDeliverCredentials(
                    requestId, customClaims, constraints, providedCredentials);

            log.info("Approved and delivered {} credentials for request {}: types={}",
                    result.getCredentialsCount(), requestId, result.getCredentialTypes());

            return ResponseEntity.ok(Map.of("status", "ISSUED"));
        } catch (NoSuchElementException e) {
            log.warn("Approval request does not exist: {}", requestId);
            return error(HttpStatus.NOT_FOUND);
        } catch (IllegalArgumentException e) {
            log.warn("Invalid approval request: {}", e.getMessage());
            return error(HttpStatus.BAD_REQUEST);
        } catch (Exception e) {
            log.error("Error approving request: {}", e.getMessage(), e);
            return error(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }


    /**
     * Reject credential request endpoint.
     *
     * @param requestId The credential request ID
     * @param requestBody Request body containing rejection reason
     * @return ResponseEntity with rejection result or error
     */
    @PostMapping(path = "/requests/{requestId}/reject")
    public ResponseEntity<?> rejectRequest(
            @PathVariable String requestId,
            @RequestBody Map<String, String> requestBody) {

        String rejectionReason = requestBody != null ? requestBody.get("reason") : null;
        if (rejectionReason == null || rejectionReason.isBlank()) {
            return error(HttpStatus.BAD_REQUEST);
        }

        try {
            boolean success = issuerAPIService.rejectCredentialRequest(requestId, rejectionReason);
            if (success) {
                log.info("Rejected credential request {}: {}", requestId, rejectionReason);
                return ResponseEntity.ok(Map.of("status", "REJECTED"));
            } else {
                return error(HttpStatus.INTERNAL_SERVER_ERROR);
            }
        } catch (NoSuchElementException e) {
            log.warn("Rejection request does not exist: {}", requestId);
            return error(HttpStatus.NOT_FOUND);
        } catch (IllegalArgumentException e) {
            log.warn("Invalid rejection request: {}", e.getMessage());
            return error(HttpStatus.BAD_REQUEST);
        } catch (Exception e) {
            log.error("Error rejecting request: {}", e.getMessage(), e);
            return error(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Lists all status lists owned by the Issuer ordered newest first.
     *
     * @return 200 with status list summaries including allocated and revoked counts
     */
    @GetMapping(path = "/status-lists")
    public ResponseEntity<List<StatusListSummaryResponse>> listStatusLists() {
        List<StatusListSummaryResponse> lists = issuerAPIService.listStatusLists().stream()
                .map(StatusListSummaryResponse::from)
                .toList();
        return ResponseEntity.ok(lists);
    }

    /**
     * Returns detailed information for a single status list, including all revoked indices.
     *
     * @param listId the status list ID
     * @return 200 with status list details, or 404 when no matching status list exists
     */
    @GetMapping(path = "/status-lists/{listId}")
    public ResponseEntity<?> getStatusListById(@PathVariable String listId) {
        return issuerAPIService.getStatusList(listId)
                .map(StatusListDetailResponse::from)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> error(HttpStatus.NOT_FOUND));
    }

    /**
     * Summary view of an Issuer status list returned by {@code GET /api/issuer/status-lists}.
     *
     * @param id status list identifier
     * @param url public URL serving the signed status list credential
     * @param issuerDid DID of the Issuer owning this list
     * @param statusPurpose status purpose (for example {@code revocation})
     * @param profile credential profile identifier
     * @param size total capacity (bits) of the list
     * @param allocatedCount number of indices allocated to issued credentials
     * @param revokedCount number of allocated indices whose revocation bit is set
     * @param createdAt timestamp when the status list was created
     */
    public record StatusListSummaryResponse(
            String id,
            String url,
            String issuerDid,
            String statusPurpose,
            String profile,
            int size,
            int allocatedCount,
            int revokedCount,
            Instant createdAt) {

        /**
         * Maps a persisted {@link StatusList} to its summary DTO.
         *
         * @param list the persisted status list
         * @return the summary DTO
         */
        public static StatusListSummaryResponse from(StatusList list) {
            return new StatusListSummaryResponse(
                    list.getId(),
                    list.getUrl(),
                    list.getIssuerDid(),
                    list.getStatusPurpose(),
                    list.getProfile() != null ? list.getProfile().getSpecAlias() : null,
                    list.getSize(),
                    list.getNextIndex(),
                    collectRevokedIndices(list).size(),
                    list.getCreatedAt());
        }
    }

    /**
     * Detailed view of an Issuer status list returned by {@code GET /api/issuer/status-lists/{listId}}.
     *
     * @param id status list identifier
     * @param url public URL serving the signed status list credential
     * @param issuerDid DID of the Issuer owning this list
     * @param statusPurpose status purpose (for example {@code revocation})
     * @param profile credential profile identifier
     * @param size total capacity (bits) of the list
     * @param allocatedCount number of indices allocated to issued credentials
     * @param revokedCount number of allocated indices whose revocation bit is set
     * @param revokedIndices sorted list of allocated indices whose revocation bit is set
     * @param createdAt timestamp when the status list was created
     */
    public record StatusListDetailResponse(
            String id,
            String url,
            String issuerDid,
            String statusPurpose,
            String profile,
            int size,
            int allocatedCount,
            int revokedCount,
            List<Integer> revokedIndices,
            Instant createdAt) {

        /**
         * Maps a persisted {@link StatusList} to its detailed DTO.
         *
         * @param list the persisted status list
         * @return the detailed DTO
         */
        public static StatusListDetailResponse from(StatusList list) {
            List<Integer> revoked = collectRevokedIndices(list);
            return new StatusListDetailResponse(
                    list.getId(),
                    list.getUrl(),
                    list.getIssuerDid(),
                    list.getStatusPurpose(),
                    list.getProfile() != null ? list.getProfile().getSpecAlias() : null,
                    list.getSize(),
                    list.getNextIndex(),
                    revoked.size(),
                    revoked,
                    list.getCreatedAt());
        }
    }

    private static List<Integer> collectRevokedIndices(StatusList list) {
        List<Integer> revoked = new ArrayList<>();
        int allocated = list.getNextIndex();
        for (int index = 0; index < allocated; index++) {
            if (list.isSet(index)) {
                revoked.add(index);
            }
        }
        return List.copyOf(revoked);
    }

    /**
     * Revoke a credential by its status list entry endpoint.
     * Sets the entry's status bit to 1 and re-signs the published status list. Revocation is not reversible.
     *
     * @param listId the status list ID, the last path segment of the credential's {@code statusListCredential}
     * @param index the credential's {@code statusListIndex}
     * @return 200 when the entry is revoked (also when it already was), 404 when the list does not exist,
     *         400 when the index has not been allocated, 500 on any other failure
     */
    @PostMapping(path = "/status-lists/{listId}/entries/{index}/revoke")
    public ResponseEntity<?> revokeStatusEntry(@PathVariable String listId, @PathVariable int index) {
        try {
            boolean revoked = issuerAPIService.revokeStatusEntry(listId, index);
            return ResponseEntity.ok(Map.of("status", revoked ? "REVOKED" : "ALREADY_REVOKED"));
        } catch (NoSuchElementException e) {
            log.warn("Revocation for unknown status list {}", listId);
            return error(HttpStatus.NOT_FOUND);
        } catch (IllegalArgumentException e) {
            log.warn("Invalid revocation request: {}", e.getMessage());
            return error(HttpStatus.BAD_REQUEST);
        } catch (Exception e) {
            log.error("Error revoking status list entry: {}", e.getMessage(), e);
            return error(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Returns Issuer metadata including supported credentials for the administration UI.
     *
     * @return 200 with Issuer metadata
     */
    @GetMapping(path = "/metadata")
    public ResponseEntity<IssuerMetadata> getIssuerMetadata() {
        return ResponseEntity.ok(issuerAPIService.getIssuerMetadata());
    }

    /**
     * Lists audit events recorded for the Issuer, optionally filtered by event type.
     *
     * @param eventType optional {@link DcpAuditEventType} name
     * @return 200 with audit events ordered newest first, or 400 when eventType is invalid
     */
    @GetMapping(path = "/audit")
    public ResponseEntity<?> listAuditEvents(@RequestParam(name = "eventType", required = false) String eventType) {
        Optional<DcpAuditEventType> typeFilter;
        if (eventType == null || eventType.isBlank()) {
            typeFilter = Optional.empty();
        } else {
            try {
                typeFilter = Optional.of(DcpAuditEventType.valueOf(eventType.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                log.warn("Invalid audit eventType filter: {}", eventType);
                return error(HttpStatus.BAD_REQUEST);
            }
        }
        List<AuditEventResponse> events = issuerAPIService.listAuditEvents(typeFilter).stream()
                .map(AuditEventResponse::from)
                .toList();
        return ResponseEntity.ok(events);
    }

    /**
     * Administrative view of a persisted DCP audit event returned by {@code GET /api/issuer/audit}.
     *
     * @param id audit event document identifier
     * @param eventType event type name
     * @param timestamp UTC timestamp when the event occurred
     * @param description human-readable event summary
     * @param source emitting module name
     * @param holderDid holder DID if applicable
     * @param issuerDid issuer DID if applicable
     * @param credentialTypes credential types involved in the event
     * @param requestId correlated credential request identifier
     * @param details optional structured metadata map
     */
    public record AuditEventResponse(
            String id,
            String eventType,
            Instant timestamp,
            String description,
            String source,
            String holderDid,
            String issuerDid,
            List<String> credentialTypes,
            String requestId,
            Map<String, Object> details) {

        /**
         * Maps a persisted {@link DcpAuditEvent} to its administrative response DTO.
         *
         * @param event the persisted audit event
         * @return the audit event response DTO
         */
        public static AuditEventResponse from(DcpAuditEvent event) {
            return new AuditEventResponse(
                    event.getId(),
                    event.getEventType() != null ? event.getEventType().name() : null,
                    event.getTimestamp(),
                    event.getDescription(),
                    event.getSource(),
                    event.getHolderDid(),
                    event.getIssuerDid(),
                    event.getCredentialTypes() != null ? List.copyOf(event.getCredentialTypes()) : List.of(),
                    event.getRequestId(),
                    event.getDetails() != null ? Map.copyOf(event.getDetails()) : Map.of());
        }
    }

    private ResponseEntity<DcpErrorResponse> error(HttpStatus status) {
        return ResponseEntity.status(status).body(DcpErrorResponse.from(status));
    }
}
