package it.eng.dcp.common.response;

import org.springframework.http.HttpStatus;

import java.util.Locale;
import java.util.Objects;

/**
 * Generic JSON error returned by DCP endpoints.
 *
 * @param error stable, lower-case HTTP status identifier
 * @param message safe, caller-facing description that does not expose exception details
 */
public record DcpErrorResponse(String error, String message) {

    /**
     * Creates a generic error response for an HTTP status.
     *
     * @param status the HTTP status
     * @return the generic response for the status
     */
    public static DcpErrorResponse from(HttpStatus status) {
        Objects.requireNonNull(status, "status");
        return new DcpErrorResponse(status.name().toLowerCase(Locale.ROOT), status.getReasonPhrase());
    }

    /**
     * Creates an error response with a safe, caller-facing message.
     *
     * @param status the HTTP status
     * @param message the fixed message to return without request-specific or internal details
     * @return the response for the status and message
     */
    public static DcpErrorResponse from(HttpStatus status, String message) {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(message, "message");
        return new DcpErrorResponse(status.name().toLowerCase(Locale.ROOT), message);
    }
}
