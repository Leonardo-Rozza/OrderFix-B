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

    private void fail(String email, int times) {
        for (int i = 0; i < times; i++) {
            limiter.checkAllowed(email);
            limiter.recordFailure(email);
        }
    }

    @Test
    void sixthAttemptAfterFiveFailuresIsRejectedWithRetryAfter() {
        fail("a@x.com", 5);
        assertThatThrownBy(() -> limiter.checkAllowed("a@x.com"))
                .isInstanceOfSatisfying(TooManyLoginAttemptsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isEqualTo(900));
        clock.advance(Duration.ofMinutes(5));
        assertThatThrownBy(() -> limiter.checkAllowed("a@x.com"))
                .isInstanceOfSatisfying(TooManyLoginAttemptsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isEqualTo(600));
    }

    @Test
    void lockoutExpiresAndCounterStartsFresh() {
        fail("a@x.com", 5);
        clock.advance(Duration.ofMinutes(15));
        limiter.checkAllowed("a@x.com");
        fail("a@x.com", 4);
        limiter.checkAllowed("a@x.com");
    }

    @Test
    void failuresOutsideTheWindowDoNotAccumulate() {
        fail("a@x.com", 4);
        clock.advance(Duration.ofMinutes(16));
        fail("a@x.com", 4);
        limiter.checkAllowed("a@x.com");
    }

    @Test
    void successClearsTheCounter() {
        fail("a@x.com", 4);
        limiter.recordSuccess("a@x.com");
        fail("a@x.com", 4);
        limiter.checkAllowed("a@x.com");
    }

    @Test
    void emailsAreNormalizedAndIndependent() {
        fail("  A@X.com ", 5);
        assertThatThrownBy(() -> limiter.checkAllowed("a@x.COM")).isInstanceOf(TooManyLoginAttemptsException.class);
        limiter.checkAllowed("b@x.com");
    }

    @Test
    void storeIsBoundedByEvictingOldEntries() {
        LoginAttemptLimiter small = new LoginAttemptLimiter(clock, 5, Duration.ofMinutes(15),
                Duration.ofMinutes(15), 3);
        for (int i = 0; i < 50; i++) small.recordFailure("user" + i + "@x.com");
        assertThat(small.size()).isLessThanOrEqualTo(3);
    }

    @Test
    void authServiceBlocksWithoutCallingTheManagerAndCountsUnknownEmails() {
        AuthenticationManager manager = mock(AuthenticationManager.class);
        when(manager.authenticate(any())).thenThrow(new BadCredentialsException("nope"));
        AuthService service = new AuthService(manager, mock(AccountSessionPolicy.class), limiter);
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> service.login("ghost@x.com", "pw")).isInstanceOf(BadCredentialsException.class);
        }
        assertThatThrownBy(() -> service.login("ghost@x.com", "pw")).isInstanceOf(TooManyLoginAttemptsException.class);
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
