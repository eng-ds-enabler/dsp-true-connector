package it.eng.dcp.issuer.rest.api;

import it.eng.dcp.common.response.DcpErrorResponse;
import it.eng.dcp.issuer.service.IssuerService;
import it.eng.dcp.issuer.service.api.IssuerAPIService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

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

    private ResponseEntity<DcpErrorResponse> error(HttpStatus status) {
        return ResponseEntity.status(status).body(DcpErrorResponse.from(status));
    }
}
