package it.eng.dcp.common.service.sts;

import java.time.Instant;

/**
 * Cache that prevents replay of Self-Issued ID Tokens (DCP v1.0.1 §4.3.3).
 *
 * <p>An entry is keyed by the participant context the token was presented to and the token's {@code jti},
 * so the same {@code jti} presented to another participant is independent. It is kept until the
 * expiry instant it was inserted with.
 *
 * <p>Implementations:
 * <ul>
 *   <li>{@link MongoJtiReplayCache}: the default; shared by every replica that uses the same MongoDB</li>
 *   <li>{@link InMemoryJtiReplayCache}: single-process, for unit tests only</li>
 * </ul>
 */
public interface JtiReplayCache {

    /**
     * Checks whether the given JTI was already seen by the participant and records it with the provided expiry.
     *
     * <p>Check and insert are a single atomic operation, so concurrent presentations of the same token
     * accept it at most once.
     *
     * @param participantContextId the participant context the token was presented to
     * @param jti The JWT ID to check and insert
     * @param expiry The instant until which this JTI must be remembered; callers pass the last instant at
     *               which the token is still accepted (its {@code exp} plus any allowed clock skew)
     * @throws IllegalStateException if the JTI is already present for the participant and not expired
     *                               (replay attack detected)
     */
    void checkAndPut(String participantContextId, String jti, Instant expiry);
}
