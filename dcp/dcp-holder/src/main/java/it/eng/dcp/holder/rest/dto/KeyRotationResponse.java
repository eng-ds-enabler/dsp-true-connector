package it.eng.dcp.holder.rest.dto;

import java.time.Instant;

/**
 * Response DTO returned after rotating a participant's signing key.
 *
 * @param newAlias  The alias of the newly generated active signing key.
 * @param rotatedAt Timestamp when the rotation completed.
 * @param message   Human-readable confirmation message.
 */
public record KeyRotationResponse(
        String newAlias,
        Instant rotatedAt,
        String message) {
}
