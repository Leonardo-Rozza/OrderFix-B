package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.auth0.jwt.interfaces.DecodedJWT;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosurePolicy;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.UnauthorizedException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;
import com.leonardorozza.mvgrreparacionesbackend.persistence.projection.AccountSessionSnapshot;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.AuthResponseDto;
import com.leonardorozza.mvgrreparacionesbackend.utils.jwt.JwtUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AccountSessionRefreshTest {

    private static final Long USER_ID = 41L;
    private static final Long TALLER_ID = 7L;
    private static final String EMAIL = "refresh@test.invalid";
    private static final Duration IDLE = Duration.ofMinutes(30);
    private static final Duration MAX = Duration.ofHours(12);

    private final UserRepository users = mock(UserRepository.class);
    private final JwtUtils jwt = new JwtUtils("refresh-fixture-secret-at-least-32-bytes", IDLE, MAX, "refresh-test", "api", 30);
    private final AccountSessionPolicy policy =
            new AccountSessionPolicy(users, mock(PasswordEncoder.class), jwt);
    private User user;

    @BeforeEach
    void setUp() {
        user = user(true);
        reload();
    }

    @Test
    void renewsWithTheSameSessionAndAFreshJtiAndALaterExpiry() throws Exception {
        Instant authTime = Instant.now().minus(Duration.ofHours(1)).truncatedTo(ChronoUnit.SECONDS);
        String current = token("sid-1", authTime);
        DecodedJWT before = jwt.verifyToken(current);
        Thread.sleep(1100);

        AuthResponseDto response = policy.refreshSession(USER_ID, TALLER_ID, current);

        DecodedJWT renewed = jwt.verifyToken(response.token());
        assertThat(response.type()).isEqualTo("Bearer");
        assertThat(response.email()).isEqualTo(EMAIL);
        assertThat(response.emailVerificado()).isTrue();
        assertThat(jwt.sessionId(renewed)).isEqualTo("sid-1");
        assertThat(jwt.authTime(renewed)).isEqualTo(authTime);
        assertThat(renewed.getId()).isNotEqualTo(before.getId());
        assertThat(renewed.getExpiresAtAsInstant()).isAfter(before.getExpiresAtAsInstant());
        assertThat(renewed.getClaim("tokenVersion").asLong()).isEqualTo(3L);
    }

    @Test
    void renewedExpiryNeverPassesAuthTimePlusMaxLifetime() {
        Instant authTime = Instant.now().minus(MAX).plus(Duration.ofMinutes(10)).truncatedTo(ChronoUnit.SECONDS);

        AuthResponseDto response = policy.refreshSession(USER_ID, TALLER_ID, token("sid-2", authTime));

        assertThat(jwt.verifyToken(response.token()).getExpiresAtAsInstant()).isEqualTo(authTime.plus(MAX));
    }

    @Test
    void refusesWithSesionVencidaOnceTheMaxLifetimePassed() {
        // exp = auth_time + max is a few seconds ago: still inside the verifier leeway, so only the policy refuses.
        Instant authTime = Instant.now().minus(MAX).minusSeconds(5).truncatedTo(ChronoUnit.SECONDS);
        String current = token("sid-3", authTime);
        assertThat(jwt.verifyToken(current)).isNotNull();

        assertThatThrownBy(() -> policy.refreshSession(USER_ID, TALLER_ID, current))
                .isInstanceOfSatisfying(UnauthorizedException.class,
                        e -> assertThat(e.getCode()).isEqualTo("SESION_VENCIDA"));
    }

    @Test
    void renewsATokenThatJustExpiredInsideTheClockSkewLeeway() throws Exception {
        JwtUtils shortIdle = new JwtUtils("refresh-fixture-secret-at-least-32-bytes",
                Duration.ofSeconds(1), MAX, "refresh-test", "api", 30);
        AccountSessionPolicy shortIdlePolicy = new AccountSessionPolicy(users, mock(PasswordEncoder.class), shortIdle);
        Instant authTime = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        String current = shortIdle.generateToken(new AuthenticatedUserPrincipal(user), TALLER_ID, "sid-skew", authTime);
        Thread.sleep(2100);
        assertThat(shortIdle.verifyToken(current).getExpiresAtAsInstant()).isBefore(Instant.now());

        AuthResponseDto response = shortIdlePolicy.refreshSession(USER_ID, TALLER_ID, current);

        assertThat(shortIdle.sessionId(shortIdle.verifyToken(response.token()))).isEqualTo("sid-skew");
    }

    @Test
    void refusesATokenSignedByAnotherKeyOrMalformed() {
        assertThatThrownBy(() -> policy.refreshSession(USER_ID, TALLER_ID, "not-a-jwt"))
                .isInstanceOfSatisfying(UnauthorizedException.class,
                        e -> assertThat(e.getCode()).isEqualTo("SESION_VENCIDA"));
    }

    @Test
    void refusesWhenTheTokenVersionWasRevoked() {
        String current = token("sid-5", Instant.now());
        user.setTokenVersion(4L);
        reload();

        assertThatThrownBy(() -> policy.refreshSession(USER_ID, TALLER_ID, current))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void refusesWhenTheAccountIsNoLongerActiveOrTheEmailChanged() {
        String current = token("sid-6", Instant.now());
        user.setEmail("otro@test.invalid");
        reload();
        assertThatThrownBy(() -> policy.refreshSession(USER_ID, TALLER_ID, current))
                .isInstanceOf(UnauthorizedException.class);

        user.setEmail(EMAIL);
        user.setActive(false);
        reload();
        assertThatThrownBy(() -> policy.refreshSession(USER_ID, TALLER_ID, current))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void keepsAnUnverifiedEmailSessionAlive() {
        user.setEmailVerificado(false);
        reload();

        AuthResponseDto response = policy.refreshSession(USER_ID, TALLER_ID, token("sid-7", Instant.now()));

        assertThat(response.emailVerificado()).isFalse();
        assertThat(jwt.sessionId(jwt.verifyToken(response.token()))).isEqualTo("sid-7");
    }

    @Test
    void keepsAClosureRestrictedSessionAlive() {
        var now = Instant.now();
        var schedule = WorkshopClosurePolicy.scheduleAt(now.minusSeconds(30));
        Taller workshop = user.getTaller();
        workshop.setCierreEstado("RESTRINGIDO");
        workshop.setCierreVersion(1);
        workshop.setCierreReferencia(UUID.randomUUID());
        workshop.setCierreConfirmadoEn(schedule.confirmedAt().atOffset(ZoneOffset.UTC));
        workshop.setCierreReversibleHasta(schedule.reversibleUntil().atOffset(ZoneOffset.UTC));
        workshop.setCierreEliminacionPrevistaEn(schedule.deletionExpectedBy().atOffset(ZoneOffset.UTC));
        reload();

        AuthResponseDto response = policy.refreshSession(USER_ID, TALLER_ID, token("sid-8", now));

        assertThat(jwt.sessionId(jwt.verifyToken(response.token()))).isEqualTo("sid-8");
    }

    private String token(String sid, Instant authTime) {
        return jwt.generateToken(new AuthenticatedUserPrincipal(user), TALLER_ID, sid, authTime);
    }

    private void reload() {
        when(users.findSessionSnapshotByIdAndTallerId(USER_ID, TALLER_ID))
                .thenReturn(Optional.of(AccountSessionSnapshot.fromUser(user)));
    }

    private static User user(boolean verified) {
        return User.builder().id(USER_ID).username("Refresh").email(EMAIL).password("hash")
                .role(UserRole.ADMIN).active(true).emailVerificado(verified).tokenVersion(3L)
                .taller(Taller.builder().id(TALLER_ID).nombre("Taller").activo(true).build()).build();
    }
}
