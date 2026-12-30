package it.eng.dcp.issuer.rest;

import it.eng.dcp.common.response.DcpErrorResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.NoSuchElementException;

/**
 * Returns generic JSON errors for uncaught Issuer endpoint failures.
 */
@Slf4j
@RestControllerAdvice(basePackages = "it.eng.dcp.issuer.rest")
public class DcpIssuerExceptionHandler extends ResponseEntityExceptionHandler {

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
     * Maps token validation failures to a generic unauthorized response.
     *
     * @param exception the authentication failure
     * @return a generic 401 response
     */
    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<DcpErrorResponse> handleUnauthorized(SecurityException exception) {
        log.warn("DCP Issuer request authentication failed");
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
        log.warn("DCP Issuer request validation failed");
        return error(HttpStatus.BAD_REQUEST);
    }

    /**
     * Maps missing Issuer resources to a generic not-found response.
     *
     * @param exception the missing resource failure
     * @return a generic 404 response
     */
    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<DcpErrorResponse> handleNotFound(NoSuchElementException exception) {
        log.warn("DCP Issuer resource was not found");
        return error(HttpStatus.NOT_FOUND);
    }

    /**
     * Maps uncaught Issuer endpoint failures to a generic internal-server-error response.
     *
     * @param exception the unexpected failure
     * @return a generic 500 response
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<DcpErrorResponse> handleUnexpected(Exception exception) {
        log.error("Unhandled DCP Issuer endpoint failure", exception);
        return error(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    private ResponseEntity<DcpErrorResponse> error(HttpStatus status) {
        return ResponseEntity.status(status).body(DcpErrorResponse.from(status));
    }
}
