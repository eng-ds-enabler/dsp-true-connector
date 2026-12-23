package it.eng.dcp.issuer.rest;

import com.nimbusds.jwt.JWTClaimsSet;
import it.eng.dcp.common.model.CredentialRequest;
import it.eng.dcp.common.model.CredentialRequestMessage;
import it.eng.dcp.common.model.DCPConstants;
import it.eng.dcp.common.model.IssuerMetadata;
import it.eng.dcp.common.response.DcpErrorResponse;
import it.eng.dcp.issuer.service.IssuerService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * REST controller for issuer-side credential operations.
 */
@RestController
@RequestMapping(path = "/${dcp.base-path.issuer:issuer}", produces = MediaType.APPLICATION_JSON_VALUE)
@Slf4j
public class IssuerController {

    private final IssuerService issuerService;

    /** Base path of the issuer controllers, {@code dcp.base-path.issuer}. */
    @Value("${dcp.base-path.issuer:issuer}")
    private String issuerBasePath = "issuer";

    @Autowired
    public IssuerController(IssuerService issuerService) {
        this.issuerService = issuerService;
    }

    /**
     * Get Issuer Metadata endpoint.
     * This is a public discovery endpoint per DCP spec 6.7 - no authentication required.
     *
     * @param authorization HTTP Authorization header with Bearer token
     * @return ResponseEntity with issuer metadata or error
     */
    @GetMapping(path = "/metadata")
    public ResponseEntity<?> getMetadata(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return error(HttpStatus.UNAUTHORIZED);
        }
        String token = authorization.substring("Bearer ".length());

        try {
            issuerService.authorizeRequest(token, null);
            IssuerMetadata metadata = issuerService.getMetadata();
            return ResponseEntity.ok(metadata);
        } catch (SecurityException e) {
            log.warn("Authorization failed for metadata request");
            return error(HttpStatus.UNAUTHORIZED);
        } catch (Exception e) {
            log.error("Error retrieving metadata: {}", e.getMessage(), e);
            return error(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Create credential request endpoint.
     *
     * @param authorization HTTP Authorization header with Bearer token
     * @param requestMessage The credential request message
     * @return ResponseEntity with created request or error
     */
    @PostMapping(path = "/credentials", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> createCredentialRequest(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody CredentialRequestMessage requestMessage) {

        log.info("Received credential request creation");

        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return error(HttpStatus.UNAUTHORIZED);
        }
        String token = authorization.substring("Bearer ".length());

        try {
            JWTClaimsSet jwtClaimsSet = issuerService.authorizeRequest(token, requestMessage.getHolderPid());
            CredentialRequest request = issuerService.createCredentialRequest(requestMessage, jwtClaimsSet);

            log.info("Created credential request: issuerPid={}, holderPid={}, credentials={}",
                    request.getIssuerPid(), request.getHolderPid(), request.getCredentialIds());

            String location = "/" + issuerBasePath + "/requests/" + request.getIssuerPid();
            return ResponseEntity.created(URI.create(location)).header(HttpHeaders.LOCATION, location).build();
        } catch (SecurityException e) {
            log.warn("Authorization failed for credential request");
            return error(HttpStatus.UNAUTHORIZED);
        } catch (IllegalArgumentException e) {
            log.warn("Invalid request: {}", e.getMessage());
            return error(HttpStatus.BAD_REQUEST);
        } catch (Exception e) {
            log.error("Error creating credential request: {}", e.getMessage(), e);
            return error(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Get credential request by ID endpoint.
     * Requires authentication per DCP spec 6.8 - only the client that made the request may access.
     *
     * @param authorization HTTP Authorization header with Bearer token
     * @param requestId The credential request ID
     * @return ResponseEntity with the request or error
     */
    @GetMapping(path = "/requests/{requestId}")
    public ResponseEntity<?> getRequest(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable String requestId) {

        // Validate authorization header
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return error(HttpStatus.UNAUTHORIZED);
        }
        String token = authorization.substring("Bearer ".length());

        try {
            // Validate the token; its subject identifies the calling client
            JWTClaimsSet claims = issuerService.authorizeRequest(token, null);

            // A request owned by another client is reported as not found so its existence is not revealed
            Optional<CredentialRequest> requestOpt = issuerService.getRequestByIssuerPid(requestId, claims.getSubject());
            if (requestOpt.isEmpty()) {
                return error(HttpStatus.NOT_FOUND);
            }

            CredentialRequest r = requestOpt.get();
            Map<String, Object> body = new HashMap<>();
            body.put("type", "CredentialStatus");
            body.put("@context", List.of(DCPConstants.DCP_CONTEXT));
            body.put("issuerPid", r.getIssuerPid());
            body.put("holderPid", r.getHolderPid());
            body.put("status", r.getStatus() != null ? r.getStatus().toString() : null);
            body.put("rejectionReason", r.getRejectionReason());
//          body.put("createdAt", r.getCreatedAt() != null ? r.getCreatedAt().toString() : null);
            return ResponseEntity.ok(body);
        } catch (SecurityException e) {
            log.warn("Authorization failed for status request");
            return error(HttpStatus.UNAUTHORIZED);
        } catch (Exception e) {
            log.error("Error retrieving request: {}", e.getMessage(), e);
            return error(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    private ResponseEntity<DcpErrorResponse> error(HttpStatus status) {
        return ResponseEntity.status(status).body(DcpErrorResponse.from(status));
    }
}
