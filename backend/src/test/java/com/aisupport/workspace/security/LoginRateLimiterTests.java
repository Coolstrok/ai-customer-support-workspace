package com.aisupport.workspace.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import com.aisupport.workspace.common.error.TooManyRequestsException;
import org.junit.jupiter.api.Test;

class LoginRateLimiterTests {

    /** A clock the test moves forward by hand. */
    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-08T10:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private final MutableClock clock = new MutableClock();
    private final LoginRateLimiter limiter = new LoginRateLimiter(clock);

    private void fail(String ip, String email, int times) {
        for (int i = 0; i < times; i++) {
            limiter.recordFailure(ip, email);
        }
    }

    @Test
    void fourFailuresAreStillAllowed() {
        fail("203.0.113.1", "a@test.local", 4);

        assertThatCode(() -> limiter.checkAllowed("203.0.113.1", "a@test.local")).doesNotThrowAnyException();
    }

    @Test
    void fiveFailuresForOneEmailBlockThatEmailFromAnyIp() {
        for (int i = 1; i <= 5; i++) {
            limiter.recordFailure("203.0.113." + i, "victim@test.local");
        }

        assertThatThrownBy(() -> limiter.checkAllowed("198.51.100.99", "victim@test.local"))
                .isInstanceOf(TooManyRequestsException.class);
        assertThatCode(() -> limiter.checkAllowed("198.51.100.99", "someone-else@test.local"))
                .doesNotThrowAnyException();
    }

    @Test
    void fiveFailuresFromOneIpBlockThatIpForAnyEmail() {
        for (int i = 1; i <= 5; i++) {
            limiter.recordFailure("203.0.113.7", "user" + i + "@test.local");
        }

        assertThatThrownBy(() -> limiter.checkAllowed("203.0.113.7", "fresh@test.local"))
                .isInstanceOf(TooManyRequestsException.class);
        assertThatCode(() -> limiter.checkAllowed("203.0.113.8", "fresh@test.local")).doesNotThrowAnyException();
    }

    @Test
    void retryAfterCountsDownToWhenTheOldestFailureExpires() {
        fail("203.0.113.1", "a@test.local", 1);
        clock.advance(Duration.ofMinutes(2));
        fail("203.0.113.1", "a@test.local", 4);

        assertThatThrownBy(() -> limiter.checkAllowed("203.0.113.1", "a@test.local"))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        ex -> assertThat(ex.getRetryAfterSeconds()).isBetween(180L, 181L));
    }

    @Test
    void windowSlidesSoOldFailuresStopCounting() {
        fail("203.0.113.1", "a@test.local", 5);
        clock.advance(LoginRateLimiter.WINDOW);

        assertThatCode(() -> limiter.checkAllowed("203.0.113.1", "a@test.local")).doesNotThrowAnyException();
    }

    @Test
    void successClearsTheEmailButNotTheIp() {
        fail("203.0.113.9", "a@test.local", 4);

        limiter.recordSuccess("a@test.local");

        // The email's count restarts: four more failures (from another IP) are still allowed.
        fail("203.0.113.10", "a@test.local", 4);
        assertThatCode(() -> limiter.checkAllowed("203.0.113.10", "a@test.local")).doesNotThrowAnyException();
        // The IP keeps its four failures: one more blocks it.
        limiter.recordFailure("203.0.113.9", "b@test.local");
        assertThatThrownBy(() -> limiter.checkAllowed("203.0.113.9", "c@test.local"))
                .isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void expiredKeysAreSweptWhenTheMapGrowsLarge() {
        for (int i = 0; i <= LoginRateLimiter.SWEEP_THRESHOLD; i++) {
            limiter.recordFailure("203.0.113.1", "spray" + i + "@test.local");
        }
        clock.advance(LoginRateLimiter.WINDOW.plusSeconds(1));

        limiter.recordFailure("203.0.113.2", "trigger@test.local");

        assertThat(limiter.trackedKeys()).isEqualTo(2); // only the trigger's ip and email keys survive
    }
}
