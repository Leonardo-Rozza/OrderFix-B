package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.exceptions.GlobalExceptionHandler;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.TooManyLoginAttemptsException;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.AuthResponseDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LoginAttemptLimiterTest {

    private MutableClock clock;
    private LoginAttemptLimiter limiter;

    @BeforeEach
    void setUp() {
        clock = new MutableClock();
        limiter = new LoginAttemptLimiter(clock, 5, Duration.ofMinutes(15), Duration.ofMinutes(15), 100);
    }

    private static final String IP = "203.0.113.5";

    /** Simulates a wrong password: the attempt is reserved up front and never cleared. */
    private void fail(String email, int times) {
        fail(email, IP, times);
    }

    private void fail(String email, String ip, int times) {
        for (int i = 0; i < times; i++) {
            limiter.reserveAttempt(email, ip);
        }
    }

    @Test
    void changingTheAddressInsideAnIpv6NetworkDoesNotStartAgain() {
        for (int index = 1; index <= 5; index++) fail("a@x.com", "2001:db8:1:2::" + index, 1);
        assertThatThrownBy(() -> limiter.reserveAttempt("a@x.com", "2001:db8:1:2::99"))
                .isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @Test
    void sixthAttemptAfterFiveFailuresIsRejectedWithRetryAfter() {
        fail("a@x.com", 5);
        assertThatThrownBy(() -> limiter.reserveAttempt("a@x.com", IP))
                .isInstanceOfSatisfying(TooManyLoginAttemptsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isEqualTo(900));
        clock.advance(Duration.ofMinutes(5));
        assertThatThrownBy(() -> limiter.reserveAttempt("a@x.com", IP))
                .isInstanceOfSatisfying(TooManyLoginAttemptsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isEqualTo(600));
    }

    @Test
    void lockoutExpiresAndCounterStartsFresh() {
        fail("a@x.com", 5);
        clock.advance(Duration.ofMinutes(15));
        fail("a@x.com", 4);
        limiter.reserveAttempt("a@x.com", IP);
    }

    @Test
    void failuresOutsideTheWindowDoNotAccumulate() {
        fail("a@x.com", 4);
        clock.advance(Duration.ofMinutes(16));
        fail("a@x.com", 4);
        limiter.reserveAttempt("a@x.com", IP);
    }

    @Test
    void successClearsTheCounter() {
        fail("a@x.com", 4);
        limiter.recordSuccess("a@x.com", IP);
        fail("a@x.com", 4);
        limiter.reserveAttempt("a@x.com", IP);
    }

    @Test
    void emailsAreNormalizedAndIndependent() {
        fail("  A@X.com ", 5);
        assertThatThrownBy(() -> limiter.reserveAttempt("a@x.COM", IP)).isInstanceOf(TooManyLoginAttemptsException.class);
        limiter.reserveAttempt("b@x.com", IP);
    }

    @Test
    void lockoutIsScopedToTheClientAddressSoAThirdPartyCannotLockTheVictimOut() {
        fail("victim@x.com", "198.51.100.66", 5);
        assertThatThrownBy(() -> limiter.reserveAttempt("victim@x.com", "198.51.100.66"))
                .isInstanceOf(TooManyLoginAttemptsException.class);
        limiter.reserveAttempt("victim@x.com", "203.0.113.77");
    }

    @Test
    void releasedReservationsDoNotCountTowardLockout() {
        for (int i = 0; i < 20; i++) {
            limiter.release(limiter.reserveAttempt("infra@x.com", IP));
        }
        fail("infra@x.com", 4);
        limiter.reserveAttempt("infra@x.com", IP); // fifth reserved attempt locks, it is still allowed through
        assertThatThrownBy(() -> limiter.reserveAttempt("infra@x.com", IP)).isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @Test
    void releasingTheReservationThatTriggeredTheLockoutUnlocksTheKey() {
        fail("a@x.com", 4);
        var fifth = limiter.reserveAttempt("a@x.com", IP);
        limiter.release(fifth);
        var again = limiter.reserveAttempt("a@x.com", IP); // not locked: back to four counted failures + this one
        assertThat(again).isNotNull();
        assertThatThrownBy(() -> limiter.reserveAttempt("a@x.com", IP)).isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @Test
    void concurrentReleasesAndFailuresKeepTheMaximumGuarantee() throws Exception {
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger accepted = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final boolean infra = i % 2 == 0;
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    var reservation = limiter.reserveAttempt("mix@x.com", IP);
                    if (infra) limiter.release(reservation); else accepted.incrementAndGet();
                } catch (TooManyLoginAttemptsException ignored) {
                    // locked
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : futures) f.get(10, TimeUnit.SECONDS);
        pool.shutdown();
        assertThat(accepted.get()).isLessThanOrEqualTo(5);
    }

    @Test
    void concurrentWrongAttemptsNeverExceedTheConfiguredMaximum() throws Exception {
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger admitted = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                try {
                    limiter.reserveAttempt("race@x.com", IP);
                    admitted.incrementAndGet(); // would call authenticate(); every attempt is wrong
                } catch (TooManyLoginAttemptsException blocked) {
                    // rejected before authenticating
                }
                return null;
            }));
        }
        ready.await();
        go.countDown();
        for (Future<?> f : futures) f.get(10, TimeUnit.SECONDS);
        pool.shutdownNow();
        assertThat(admitted.get()).isEqualTo(5);
    }

    @Test
    void storeIsBoundedByEvictingOldEntries() {
        LoginAttemptLimiter small = new LoginAttemptLimiter(clock, 5, Duration.ofMinutes(15),
                Duration.ofMinutes(15), 3);
        for (int i = 0; i < 50; i++) small.reserveAttempt("user" + i + "@x.com", IP);
        assertThat(small.size()).isLessThanOrEqualTo(3);
    }

    @Test
    void lockedEntrySurvivesFloodingWithJunkKeys() {
        int maxEntries = 10;
        LoginAttemptLimiter small = new LoginAttemptLimiter(clock, 5, Duration.ofMinutes(15),
                Duration.ofMinutes(15), maxEntries);
        for (int i = 0; i < 5; i++) small.reserveAttempt("victim@x.com", IP);
        for (int i = 0; i < 2 * maxEntries; i++) small.reserveAttempt("junk" + i + "@x.com", IP);
        assertThat(small.size()).isLessThanOrEqualTo(maxEntries);
        assertThatThrownBy(() -> small.reserveAttempt("victim@x.com", IP))
                .isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @Test
    void whenEveryEntryIsLockedTheOldestLockedOneIsEvicted() {
        LoginAttemptLimiter small = new LoginAttemptLimiter(clock, 1, Duration.ofMinutes(15),
                Duration.ofMinutes(15), 2);
        small.reserveAttempt("a@x.com", IP);
        small.reserveAttempt("b@x.com", IP);
        small.reserveAttempt("c@x.com", IP);
        assertThat(small.size()).isEqualTo(2);
        small.reserveAttempt("a@x.com", IP); // evicted: starts fresh instead of being rejected
        assertThatThrownBy(() -> small.reserveAttempt("c@x.com", IP))
                .isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @Test
    void authServiceBlocksWithoutCallingTheManagerAndCountsUnknownEmails() {
        AuthenticationManager manager = mock(AuthenticationManager.class);
        when(manager.authenticate(any())).thenThrow(new BadCredentialsException("nope"));
        AuthService service = new AuthService(manager, mock(AccountSessionPolicy.class), limiter, mock(TitularAccessGuard.class));
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> service.login("ghost@x.com", "pw", IP)).isInstanceOf(BadCredentialsException.class);
        }
        assertThatThrownBy(() -> service.login("ghost@x.com", "pw", IP)).isInstanceOf(TooManyLoginAttemptsException.class);
        verify(manager, times(5)).authenticate(any());
    }

    @Test
    void lockoutResponseIs429AndGenericWithRetryAfter() {
        var response = new GlobalExceptionHandler().handleTooManyLoginAttempts(
                new TooManyLoginAttemptsException(90), new MockHttpServletRequest("POST", "/api/auth/login"));
        assertThat(response.getStatusCode().value()).isEqualTo(429);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("90");
        assertThat(response.getBody().getMessage()).doesNotContain("@");
        assertThat(response.getBody().getError()).isEqualTo("Demasiadas solicitudes");
    }

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-08T10:00:00Z");
        void advance(Duration d) { now = now.plus(d); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
