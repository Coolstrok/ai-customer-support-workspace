package com.aisupport.workspace.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.aisupport.workspace.common.error.TooManyRequestsException;
import org.springframework.stereotype.Component;

/**
 * Limits failed logins (NFR-SEC-6): at most {@value #MAX_FAILURES} failures per {@link #WINDOW} per client IP and,
 * separately, per email. Either limit blocks further attempts with 429 until the oldest failure in the window
 * expires; a blocked attempt does not check the password at all.
 *
 * <ul>
 *   <li>The per-email limit stops guessing one account's password from many IPs.</li>
 *   <li>The per-IP limit stops trying many accounts from one IP. It is best-effort, because a client can
 *       forge {@code X-Forwarded-For} (see {@link com.aisupport.workspace.common.ClientIp}).</li>
 *   <li>A successful login clears that email's failures.</li>
 * </ul>
 *
 * <p>In memory, which is enough for the single Render instance; a restart clears it. The map is swept when it
 * grows past {@value #SWEEP_THRESHOLD} keys, so memory stays bounded under a spray of random emails.
 */
@Component
public class LoginRateLimiter {

    static final int MAX_FAILURES = 5;
    static final Duration WINDOW = Duration.ofMinutes(5);
    static final int SWEEP_THRESHOLD = 10_000;

    private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();
    private final Clock clock;

    public LoginRateLimiter(Clock clock) {
        this.clock = clock;
    }

    /** @throws TooManyRequestsException if the IP or the email has reached the limit */
    public void checkAllowed(String ip, String email) {
        Instant now = clock.instant();
        long retryAfter = Math.max(secondsUntilAllowed(ipKey(ip), now), secondsUntilAllowed(emailKey(email), now));
        if (retryAfter > 0) {
            throw new TooManyRequestsException("Too many failed login attempts. Try again later.", retryAfter);
        }
    }

    public void recordFailure(String ip, String email) {
        Instant now = clock.instant();
        add(ipKey(ip), now);
        add(emailKey(email), now);
        if (failures.size() > SWEEP_THRESHOLD) {
            failures.keySet().forEach(key -> failures.computeIfPresent(key, (k, times) -> pruned(times, now)));
        }
    }

    public void recordSuccess(String email) {
        failures.remove(emailKey(email));
    }

    int trackedKeys() {
        return failures.size();
    }

    private long secondsUntilAllowed(String key, Instant now) {
        long[] seconds = {0};
        failures.computeIfPresent(key, (k, times) -> {
            Deque<Instant> remaining = pruned(times, now);
            if (remaining != null && remaining.size() >= MAX_FAILURES) {
                Instant freeAt = remaining.peekFirst().plus(WINDOW);
                seconds[0] = Math.max(1, Duration.between(now, freeAt).toSeconds() + 1);
            }
            return remaining;
        });
        return seconds[0];
    }

    private void add(String key, Instant now) {
        failures.compute(key, (k, times) -> {
            Deque<Instant> deque = times == null ? new ArrayDeque<>() : times;
            pruned(deque, now);
            deque.addLast(now);
            // Only the newest MAX_FAILURES matter for the decision; cap memory per key.
            while (deque.size() > MAX_FAILURES) {
                deque.removeFirst();
            }
            return deque;
        });
    }

    /** Drops failures older than the window; returns {@code null} (removing the key) when none remain. */
    private static Deque<Instant> pruned(Deque<Instant> times, Instant now) {
        Instant cutoff = now.minus(WINDOW);
        while (!times.isEmpty() && !times.peekFirst().isAfter(cutoff)) {
            times.removeFirst();
        }
        return times.isEmpty() ? null : times;
    }

    private static String ipKey(String ip) {
        return "ip:" + (ip == null ? "unknown" : ip);
    }

    private static String emailKey(String email) {
        return "email:" + email;
    }
}
