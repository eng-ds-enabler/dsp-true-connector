package it.eng.dcp.holder.rest.dto;

/**
 * Structured error response DTO for DCP holder management endpoints.
 *
 * @param error   Short machine-readable error code or title.
 * @param message Human-readable description of the error.
 */
public record DcpErrorResponse(
        String error,
        String message) {
}
