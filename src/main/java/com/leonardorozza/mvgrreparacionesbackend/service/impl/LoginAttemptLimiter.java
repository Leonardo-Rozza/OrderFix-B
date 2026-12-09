package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.exceptions.TooManyLoginAttemptsException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * In-memory login backoff keyed by normalized email plus client address, so a third party
 * cannot lock a victim out from other addresses. Every attempt is reserved (counted) under the
 * lock before authenticating, so concurrent wrong guesses can never exceed {@code maxFailures}
 * per window; a success clears the entry. After {@code maxFailures} reserved attempts within
 * {@code window} the key is rejected for {@code lockout}. Unknown emails are counted exactly
 * like known ones so the behavior never reveals whether an account exists. The store is bounded:
 * when full, the oldest non-locked entry is evicted and a locked one only if all are locked.
 * State is per instance and lost on restart.
 */
@Component
public class LoginAttemptLimiter {

    static final int DEFAULT_MAX_FAILURES = 5;
    static final String DEFAULT_WINDOW = "15m";
    static final String DEFAULT_LOCKOUT = "15m";
    static final int DEFAULT_MAX_ENTRIES = 10_000;

    private static final int MAX_KEY_LENGTH = 320;
    private static final int MAX_ADDRESS_LENGTH = 64;

    private final Clock clock;
    private final int maxFailures;
    private final long windowMillis;
    private final long lockoutMillis;
    private final int maxEntries;
    private final Map<String, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);

    public LoginAttemptLimiter(Clock clock,
                               @Value("${security.login-backoff.max-failures:" + DEFAULT_MAX_FAILURES + "}") int maxFailures,
                               @Value("${security.login-backoff.window:" + DEFAULT_WINDOW + "}") Duration window,
                               @Value("${security.login-backoff.lockout:" + DEFAULT_LOCKOUT + "}") Duration lockout,
                               @Value("${security.login-backoff.max-entries:" + DEFAULT_MAX_ENTRIES + "}") int maxEntries) {
        if (maxFailures < 1 || maxEntries < 1 || window.toMillis() < 1 || lockout.toMillis() < 1) {
            throw new IllegalStateException("security.login-backoff.* inválido");
        }
        this.clock = clock;
        this.maxFailures = maxFailures;
        this.windowMillis = window.toMillis();
        this.lockoutMillis = lockout.toMillis();
        this.maxEntries = maxEntries;
    }

    /**
     * Atomically rejects while the key is locked, otherwise counts this attempt as a failure.
     * Call {@link #recordSuccess} afterwards if authentication succeeds.
     *
     * @throws TooManyLoginAttemptsException while the (email, address) pair is locked out
     */
    public void reserveAttempt(String email, String clientAddress) {
        long now = clock.millis();
        String key = key(email, clientAddress);
        synchronized (entries) {
            Entry entry = entries.get(key);
            if (entry != null && entry.lockedUntil > now) {
                throw new TooManyLoginAttemptsException((entry.lockedUntil - now + 999) / 1_000);
            }
            if (entry == null) {
                evictIfFull(now);
                entry = new Entry();
                entries.put(key, entry);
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

    public void recordSuccess(String email, String clientAddress) {
        synchronized (entries) {
            entries.remove(key(email, clientAddress));
        }
    }

    int size() {
        synchronized (entries) {
            return entries.size();
        }
    }

    /** Caller holds the lock. Makes room for one more entry: oldest non-locked, else oldest locked. */
    private void evictIfFull(long now) {
        if (entries.size() < maxEntries) return;
        Iterator<Entry> oldestFirst = entries.values().iterator();
        while (oldestFirst.hasNext()) {
            if (oldestFirst.next().lockedUntil <= now) {
                oldestFirst.remove();
                return;
            }
        }
        Iterator<Entry> allLocked = entries.values().iterator();
        allLocked.next();
        allLocked.remove();
    }

    private static String key(String email, String clientAddress) {
        String normalized = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() > MAX_KEY_LENGTH) normalized = normalized.substring(0, MAX_KEY_LENGTH);
        String address = clientAddress == null ? "unknown" : clientAddress.trim();
        if (address.length() > MAX_ADDRESS_LENGTH) address = address.substring(0, MAX_ADDRESS_LENGTH);
        return normalized + '|' + address;
    }

    private static final class Entry {
        private int failures;
        private long windowStart;
        private long lockedUntil;
    }
}
