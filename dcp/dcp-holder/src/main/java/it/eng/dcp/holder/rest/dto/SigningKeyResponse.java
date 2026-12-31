package it.eng.dcp.holder.rest.dto;

import java.time.Instant;

/**
 * Response DTO describing a participant signing key and its rotation lifecycle status.
 *
 * @param id                The key metadata identifier.
 * @param alias             The key alias.
 * @param active            Whether the key is currently active for signing.
 * @param archived          Whether the key has been archived.
 * @param createdAt         Timestamp when the key was created.
 * @param archivedAt        Timestamp when the key was archived, if applicable.
 * @param withinGracePeriod Whether an archived key is still within the configured verification grace period.
 */
public record SigningKeyResponse(
        String id,
        String alias,
        boolean active,
        boolean archived,
        Instant createdAt,
        Instant archivedAt,
        boolean withinGracePeriod) {
}
