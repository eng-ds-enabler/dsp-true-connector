package it.eng.dcp.holder.rest;

import it.eng.dcp.common.participant.ParticipantForbiddenException;
import it.eng.dcp.common.participant.ParticipantNotFoundException;
import it.eng.dcp.common.response.DcpErrorResponse;
import it.eng.dcp.holder.exception.CredentialOfferForbiddenException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Returns generic JSON errors for uncaught Holder endpoint failures.
 *
 * <p>Runs before host-wide exception advice so framework errors such as malformed JSON retain the DCP error shape.
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackages = "it.eng.dcp.holder.rest")
public class DcpHolderExceptionHandler extends ResponseEntityExceptionHandler {

    /**
     * Replaces framework-generated error bodies with the shared DCP error shape.
     *
     * @param exception the exception handled by Spring MVC
     * @param body the framework-generated response body
     * @param headers response headers
     * @param status the HTTP status
     * @param request the web request
     * @return the generic JSON response with the original status and headers
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body, HttpHeaders headers,
                                                              HttpStatusCode status, WebRequest request) {
        DcpErrorResponse error = DcpErrorResponse.from(HttpStatus.valueOf(status.value()));
        return super.handleExceptionInternal(exception, error, headers, status, request);
    }

    /**
     * Maps unknown participants to a generic not-found response.
     *
     * @param exception the participant lookup failure
     * @return a generic 404 response
     */
    @ExceptionHandler(ParticipantNotFoundException.class)
    public ResponseEntity<DcpErrorResponse> handleParticipantNotFound(ParticipantNotFoundException exception) {
        log.warn("DCP request addressed an unknown or disabled participant");
        return error(HttpStatus.NOT_FOUND);
    }

    /**
     * Maps forbidden participant administration to a generic forbidden response.
     *
     * @param exception the authorization failure
     * @return a generic 403 response
     */
    @ExceptionHandler({ParticipantForbiddenException.class, CredentialOfferForbiddenException.class})
    public ResponseEntity<DcpErrorResponse> handleForbidden(RuntimeException exception) {
        log.warn("DCP request is forbidden");
        return error(HttpStatus.FORBIDDEN);
    }

    /**
     * Maps token validation failures to a generic unauthorized response.
     *
     * @param exception the authentication failure
     * @return a generic 401 response
     */
    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<DcpErrorResponse> handleUnauthorized(SecurityException exception) {
        log.warn("DCP request authentication failed");
        return error(HttpStatus.UNAUTHORIZED);
    }

    /**
     * Maps invalid request values to a generic bad-request response.
     *
     * @param exception the validation failure
     * @return a generic 400 response
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<DcpErrorResponse> handleBadRequest(IllegalArgumentException exception) {
        log.warn("DCP request validation failed");
        return error(HttpStatus.BAD_REQUEST);
    }

    /**
     * Maps uncaught Holder endpoint failures to a generic internal-server-error response.
     *
     * @param exception the unexpected failure
     * @return a generic 500 response
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<DcpErrorResponse> handleUnexpected(Exception exception) {
        log.error("Unhandled DCP Holder endpoint failure", exception);
        return error(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    private ResponseEntity<DcpErrorResponse> error(HttpStatus status) {
        return ResponseEntity.status(status).body(DcpErrorResponse.from(status));
    }
}
