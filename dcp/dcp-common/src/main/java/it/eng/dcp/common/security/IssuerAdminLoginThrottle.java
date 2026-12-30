package it.eng.dcp.common.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

final class IssuerAdminLoginThrottle {

    private final int maxFailures;
    private final Duration failureWindow;
    private final Duration lockoutDuration;
    private final Clock clock;
    private final ConcurrentMap<LoginKey, FailureState> failures = new ConcurrentHashMap<>();

    IssuerAdminLoginThrottle(DcpIssuerAdminLockoutProperties properties) {
        this(properties, Clock.systemUTC());
    }

    IssuerAdminLoginThrottle(DcpIssuerAdminLockoutProperties properties, Clock clock) {
        Objects.requireNonNull(properties, "properties");
        this.maxFailures = properties.getMaxFailures();
        this.failureWindow = requirePositive(properties.getFailureWindow(), "failure-window");
        this.lockoutDuration = requirePositive(properties.getLockoutDuration(), "lockout-duration");
        if (maxFailures < 1) {
            throw new IllegalArgumentException("dcp.issuer.admin.lockout.max-failures must be at least 1");
        }
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    boolean isLockedOut(String username, String clientIp) {
        Optional<LoginKey> key = loginKey(username, clientIp);
        if (key.isEmpty()) {
            return false;
        }
        FailureState state = failures.get(key.get());
        if (state == null) {
            return false;
        }
        Instant now = clock.instant();
        if (state.lockedUntil() != null && now.isBefore(state.lockedUntil())) {
            return true;
        }
        if (state.lockedUntil() != null || !now.isBefore(state.windowEndsAt())) {
            failures.remove(key.get(), state);
        }
        return false;
    }

    void recordFailure(String username, String clientIp) {
        Optional<LoginKey> key = loginKey(username, clientIp);
        if (key.isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        failures.compute(key.get(), (loginKey, current) -> {
            if (current != null && current.lockedUntil() != null && now.isBefore(current.lockedUntil())) {
                return current;
            }
            if (current == null || !now.isBefore(current.windowEndsAt())) {
                Instant lockedUntil = maxFailures == 1 ? now.plus(lockoutDuration) : null;
                return new FailureState(1, now.plus(failureWindow), lockedUntil);
            }
            int count = current.count() + 1;
            Instant lockedUntil = count >= maxFailures ? now.plus(lockoutDuration) : null;
            return new FailureState(count, current.windowEndsAt(), lockedUntil);
        });
    }

    void reset(String username, String clientIp) {
        loginKey(username, clientIp).ifPresent(failures::remove);
    }

    private static Optional<LoginKey> loginKey(String username, String clientIp) {
        if (username == null || username.isBlank() || clientIp == null || clientIp.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new LoginKey(username.strip().toLowerCase(Locale.ROOT), clientIp));
    }

    private static Duration requirePositive(Duration duration, String property) {
        if (duration == null || duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException("dcp.issuer.admin.lockout." + property + " must be positive");
        }
        return duration;
    }

    private record LoginKey(String username, String clientIp) {
    }

    private record FailureState(int count, Instant windowEndsAt, Instant lockedUntil) {
    }
}
