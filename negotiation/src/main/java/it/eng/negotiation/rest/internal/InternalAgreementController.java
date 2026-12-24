package it.eng.negotiation.rest.internal;

import io.swagger.v3.oas.annotations.Hidden;
import it.eng.negotiation.service.AgreementAPIService;
import it.eng.tools.controller.ApiEndpoints;
import it.eng.tools.response.GenericApiResponse;
import it.eng.tools.usagecontrol.PolicyEnforcementResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal endpoint that enforces an agreement for the connector's own loopback calls.
 *
 * <p>Served under {@code /internal/**}, which accepts only an internal-call token from this process sent
 * from loopback, and is not part of the published OpenAPI documentation.
 */
@Hidden
@RestController
@RequestMapping(produces = MediaType.APPLICATION_JSON_VALUE, path = ApiEndpoints.INTERNAL_AGREEMENTS_V1)
@Slf4j
public class InternalAgreementController {

    private final AgreementAPIService agreementAPIService;

    /**
     * Creates the controller.
     *
     * @param agreementAPIService the service that evaluates the agreement policy
     */
    public InternalAgreementController(AgreementAPIService agreementAPIService) {
        super();
        this.agreementAPIService = agreementAPIService;
    }

    /**
     * Enforce an agreement by its ID.
     *
     * @param agreementId the ID of the agreement to enforce
     * @param skipCount   when {@code true}, COUNT constraints are skipped (used for provider-side checks)
     * @return ResponseEntity with an explicit {@link PolicyEnforcementResult}
     */
    @PostMapping(path = "/{agreementId}/enforce", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<GenericApiResponse<PolicyEnforcementResult>> enforceAgreement(
            @PathVariable String agreementId,
            @RequestParam(name = "skipCount", defaultValue = "false") boolean skipCount) {
        log.info("Enforcing agreement - DSP ID {} (skipCount={})", agreementId, skipCount);
        if (skipCount) {
            agreementAPIService.enforceAgreement(agreementId, true);
        } else {
            agreementAPIService.enforceAgreement(agreementId);
        }
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(GenericApiResponse.success(
                        PolicyEnforcementResult.allow("Agreement enforcement is valid"),
                        "Agreement enforcement is ok"));
    }

}
