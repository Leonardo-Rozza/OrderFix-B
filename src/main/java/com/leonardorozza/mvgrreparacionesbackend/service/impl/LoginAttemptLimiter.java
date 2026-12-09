package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.exceptions.TooManyLoginAttemptsException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * In-memory per-account login backoff, keyed by normalized email. After {@code maxFailures}
 * failures within {@code window} the email is rejected for {@code lockout}; a success clears the
 * counter. Unknown emails are counted exactly like known ones so the behavior never reveals
 * whether an account exists. The store is a bounded LRU map: under flooding the least recently
 * used entries are evicted. State is per instance and lost on restart.
 */
@Component
public class LoginAttemptLimiter {

    private static final int MAX_KEY_LENGTH = 320;

    private final Clock clock;
    private final int maxFailures;
    private final long windowMillis;
    private final long lockoutMillis;
    private final Map<String, Entry> entries;

    @Autowired
    public LoginAttemptLimiter(Clock clock,
                               @Value("${security.login-backoff.max-failures:5}") int maxFailures,
                               @Value("${security.login-backoff.window:15m}") Duration window,
                               @Value("${security.login-backoff.lockout:15m}") Duration lockout,
                               @Value("${security.login-backoff.max-entries:10000}") int maxEntries) {
        if (maxFailures < 1 || maxEntries < 1 || window.toMillis() < 1 || lockout.toMillis() < 1) {
            throw new IllegalStateException("security.login-backoff.* inválido");
        }
        this.clock = clock;
        this.maxFailures = maxFailures;
        this.windowMillis = window.toMillis();
        this.lockoutMillis = lockout.toMillis();
        this.entries = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) {
                return size() > maxEntries;
            }
        };
    }

    public LoginAttemptLimiter() {
        this(Clock.systemUTC(), 5, Duration.ofMinutes(15), Duration.ofMinutes(15), 10_000);
    }

    /** Throws {@link TooManyLoginAttemptsException} while the email is locked out. */
    public void checkAllowed(String email) {
        long now = clock.millis();
        synchronized (entries) {
            Entry entry = entries.get(key(email));
            if (entry != null && entry.lockedUntil > now) {
                throw new TooManyLoginAttemptsException((entry.lockedUntil - now + 999) / 1_000);
            }
        }
    }

    public void recordFailure(String email) {
        long now = clock.millis();
        synchronized (entries) {
            Entry entry = entries.computeIfAbsent(key(email), ignored -> new Entry());
            if (entry.lockedUntil > now) {
                return; // already locked: do not extend the lockout
            }
            if (entry.failures == 0 || now - entry.windowStart >= windowMillis) {
                entry.failures = 0;
                entry.windowStart = now;
            }
            if (++entry.failures >= maxFailures) {
                entry.lockedUntil = now + lockoutMillis;
                entry.failures = 0;
            }
        }
    }

    public void recordSuccess(String email) {
        synchronized (entries) {
            entries.remove(key(email));
        }
    }

    int size() {
        synchronized (entries) {
            return entries.size();
        }
    }

    private static String key(String email) {
        String normalized = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        return normalized.length() <= MAX_KEY_LENGTH ? normalized : normalized.substring(0, MAX_KEY_LENGTH);
    }

    private static final class Entry {
        private int failures;
        private long windowStart;
        private long lockedUntil;
    }
}
