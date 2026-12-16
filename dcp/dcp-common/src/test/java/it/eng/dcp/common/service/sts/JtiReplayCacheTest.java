package it.eng.dcp.common.service.sts;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Lifetime and participant scoping of {@link InMemoryJtiReplayCache} entries.
 */
class JtiReplayCacheTest {

    private static final String PARTICIPANT_A = "participant-a";
    private static final String PARTICIPANT_B = "participant-b";

    @Test
    @DisplayName("an entry is kept until the given instant, not only until the token's exp")
    void entryKeptUntilGivenInstant() {
        InMemoryJtiReplayCache cache = new InMemoryJtiReplayCache();
        // Token exp already passed, but the token is still accepted inside the clock-skew window
        Instant expPlusSkew = Instant.now().plusSeconds(60);

        cache.checkAndPut(PARTICIPANT_A, "jti-skew", expPlusSkew);

        assertThrows(IllegalStateException.class, () -> cache.checkAndPut(PARTICIPANT_A, "jti-skew", expPlusSkew));
    }

    @Test
    @DisplayName("an entry is purged after the given instant and the jti can be stored again")
    void entryPurgedAfterGivenInstant() throws InterruptedException {
        InMemoryJtiReplayCache cache = new InMemoryJtiReplayCache();
        cache.checkAndPut(PARTICIPANT_A, "jti-old", Instant.now().plusMillis(100));
        Thread.sleep(200);

        assertDoesNotThrow(() -> cache.checkAndPut(PARTICIPANT_A, "jti-old", Instant.now().plusSeconds(60)));
    }

    @Test
    @DisplayName("the same jti under another participant is independent")
    void sameJtiUnderAnotherParticipantIsIndependent() {
        InMemoryJtiReplayCache cache = new InMemoryJtiReplayCache();
        Instant expiry = Instant.now().plusSeconds(60);
        cache.checkAndPut(PARTICIPANT_A, "jti-shared", expiry);

        assertDoesNotThrow(() -> cache.checkAndPut(PARTICIPANT_B, "jti-shared", expiry));
        assertThrows(IllegalStateException.class, () -> cache.checkAndPut(PARTICIPANT_B, "jti-shared", expiry));
    }

    @Test
    @DisplayName("a missing participant context is rejected")
    void missingParticipantIsRejected() {
        InMemoryJtiReplayCache cache = new InMemoryJtiReplayCache();
        Instant expiry = Instant.now().plusSeconds(60);

        assertThrows(NullPointerException.class, () -> cache.checkAndPut(null, "jti", expiry));
    }
}
