package it.eng.dcp.common.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IssuerAdminLoginThrottleTest {

    private static final Instant START = Instant.parse("2026-12-24T12:00:00Z");

    @Test
    @DisplayName("Uses safe default lockout settings")
    void properties_defaultSettings() {
        DcpIssuerAdminLockoutProperties properties = new DcpIssuerAdminLockoutProperties();

        assertEquals(5, properties.getMaxFailures());
        assertEquals(Duration.ofMinutes(15), properties.getFailureWindow());
        assertEquals(Duration.ofMinutes(15), properties.getLockoutDuration());
    }

    @Test
    @DisplayName("Locks the username and IP after the configured number of failures")
    void failedAttempts_reachThreshold_locksAccount() {
        MutableClock clock = new MutableClock(START);
        IssuerAdminLoginThrottle throttle = new IssuerAdminLoginThrottle(properties(2), clock);

        throttle.recordFailure("admin", "192.0.2.1");
        assertFalse(throttle.isLockedOut("admin", "192.0.2.1"));

        throttle.recordFailure("admin", "192.0.2.1");

        assertTrue(throttle.isLockedOut("admin", "192.0.2.1"));
    }

    @Test
    @DisplayName("Expires failures outside the configured window")
    void failedAttempts_outsideWindow_startNewWindow() {
        MutableClock clock = new MutableClock(START);
        IssuerAdminLoginThrottle throttle = new IssuerAdminLoginThrottle(properties(2), clock);

        throttle.recordFailure("admin", "192.0.2.1");
        clock.advance(Duration.ofMinutes(11));
        throttle.recordFailure("admin", "192.0.2.1");

        assertFalse(throttle.isLockedOut("admin", "192.0.2.1"));
    }

    @Test
    @DisplayName("Expires the lockout after its configured duration")
    void lockout_durationExpires_allowsNextAttempt() {
        MutableClock clock = new MutableClock(START);
        IssuerAdminLoginThrottle throttle = new IssuerAdminLoginThrottle(properties(1), clock);
        throttle.recordFailure("admin", "192.0.2.1");

        clock.advance(Duration.ofMinutes(5));

        assertFalse(throttle.isLockedOut("admin", "192.0.2.1"));
    }

    @Test
    @DisplayName("Successful authentication resets failures for the username and IP")
    void successfulAuthentication_resetsFailures() {
        MutableClock clock = new MutableClock(START);
        IssuerAdminLoginThrottle throttle = new IssuerAdminLoginThrottle(properties(2), clock);
        throttle.recordFailure("admin", "192.0.2.1");

        throttle.reset("admin", "192.0.2.1");
        throttle.recordFailure("admin", "192.0.2.1");

        assertFalse(throttle.isLockedOut("admin", "192.0.2.1"));
    }

    @Test
    @DisplayName("Separates keys by username and IP while normalizing username case")
    void attempts_haveIndependentUsernameAndIpKeys() {
        MutableClock clock = new MutableClock(START);
        IssuerAdminLoginThrottle throttle = new IssuerAdminLoginThrottle(properties(1), clock);
        throttle.recordFailure("Admin", "192.0.2.1");

        assertTrue(throttle.isLockedOut("admin", "192.0.2.1"));
        assertFalse(throttle.isLockedOut("admin", "192.0.2.2"));
        assertFalse(throttle.isLockedOut("another-admin", "192.0.2.1"));
    }

    private static DcpIssuerAdminLockoutProperties properties(int maxFailures) {
        DcpIssuerAdminLockoutProperties properties = new DcpIssuerAdminLockoutProperties();
        properties.setMaxFailures(maxFailures);
        properties.setFailureWindow(Duration.ofMinutes(10));
        properties.setLockoutDuration(Duration.ofMinutes(5));
        return properties;
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }

        private void advance(Duration duration) {
            instant = instant.plus(duration);
        }
    }
}
