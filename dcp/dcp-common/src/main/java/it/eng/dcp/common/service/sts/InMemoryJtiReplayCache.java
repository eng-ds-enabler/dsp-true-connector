package it.eng.dcp.common.service.sts;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * In-memory JTI replay cache backed by a ConcurrentHashMap, for unit tests only. Not shared across
 * replicas; the application uses {@link MongoJtiReplayCache}.
 *
 * <p>An entry is kept until the expiry instant it was inserted with and purged lazily after it; a
 * second insert of the same JTI for the same participant before that instant is a replay.
 */
public class InMemoryJtiReplayCache implements JtiReplayCache {

    private final Map<ReplayKey, Instant> store = new ConcurrentHashMap<>();

    @Override
    public void checkAndPut(String participantContextId, String jti, Instant expiry) {
        Objects.requireNonNull(participantContextId, "participantContextId");
        Objects.requireNonNull(jti, "jti");
        Objects.requireNonNull(expiry, "expiry");
        Instant now = Instant.now();
        // An entry is still valid at its expiry instant itself, as validation accepts a token at exp + skew
        store.entrySet().removeIf(e -> e.getValue().isBefore(now));

        AtomicBoolean replay = new AtomicBoolean();
        store.compute(new ReplayKey(participantContextId, jti), (key, prev) -> {
            if (prev != null && !prev.isBefore(now)) {
                replay.set(true);
                return prev;
            }
            return expiry;
        });
        if (replay.get()) {
            throw new IllegalStateException("Replay detected for jti: " + jti);
        }
    }

    private record ReplayKey(String participantContextId, String jti) {
    }
}
