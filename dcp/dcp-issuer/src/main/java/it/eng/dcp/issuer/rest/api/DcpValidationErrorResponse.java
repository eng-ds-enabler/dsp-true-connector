package it.eng.dcp.issuer.rest.api;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Structured error response for Issuer Admin CRUD and validation endpoints, carrying a safe
 * user-facing detail message and optional field-level validation errors.
 *
 * @param status HTTP status code
 * @param error HTTP status reason phrase
 * @param detail safe, user-facing explanation of the validation or conflict failure
 * @param fieldErrors optional map of field path to validation message
 */
public record DcpValidationErrorResponse(
        int status,
        String error,
        String detail,
        Map<String, String> fieldErrors) {

    /**
     * Creates an error response with a status and detail message and no field errors.
     *
     * @param status the HTTP status
     * @param detail the safe user-facing detail message
     * @return the error response
     */
    public static DcpValidationErrorResponse of(HttpStatus status, String detail) {
        return new DcpValidationErrorResponse(status.value(), status.getReasonPhrase(), detail, Map.of());
    }

    /**
     * Creates an error response with a status, detail message, and field-level validation errors.
     *
     * @param status the HTTP status
     * @param detail the safe user-facing detail message
     * @param fieldErrors map of field path to error message (empty when null)
     * @return the error response
     */
    public static DcpValidationErrorResponse of(HttpStatus status, String detail, Map<String, String> fieldErrors) {
        Map<String, String> safeFields = fieldErrors == null ? Map.of() : Map.copyOf(fieldErrors);
        return new DcpValidationErrorResponse(status.value(), status.getReasonPhrase(), detail, safeFields);
    }
}
