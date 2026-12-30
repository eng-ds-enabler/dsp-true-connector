package it.eng.dcp.service;

import it.eng.dcp.holder.service.PresentationRateLimiter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PresentationRateLimiterTest {

    private static final String VERIFIER_DID = "did:web:verifier.example";
    private static final int CAPACITY = 5;

    @Test
    @DisplayName("Exhausting one participant's budget for a Verifier does not limit another participant")
    void participantsHaveIndependentBudgets() {
        PresentationRateLimiter limiter = new PresentationRateLimiter();
        IntStream.range(0, CAPACITY).forEach(i -> assertTrue(limiter.tryConsume("tenant-a", VERIFIER_DID)));

        assertFalse(limiter.tryConsume("tenant-a", VERIFIER_DID));
        assertTrue(limiter.tryConsume("tenant-b", VERIFIER_DID));
    }

    @Test
    @DisplayName("Within one participant each Verifier DID has its own budget")
    void callersHaveIndependentBudgets() {
        PresentationRateLimiter limiter = new PresentationRateLimiter();
        IntStream.range(0, CAPACITY).forEach(i -> limiter.tryConsume("tenant-a", VERIFIER_DID));

        assertTrue(limiter.tryConsume("tenant-a", "did:web:other-verifier.example"));
    }

    @ParameterizedTest
    @CsvSource(value = {"NULL,did:web:verifier.example", "' ',did:web:verifier.example", "tenant-a,NULL", "tenant-a,' '"},
            nullValues = "NULL")
    @DisplayName("A missing participant or caller DID is rate limited")
    void missingKeyPartIsRejected(String participantContextId, String callerDid) {
        assertFalse(new PresentationRateLimiter().tryConsume(participantContextId, callerDid));
    }
}
