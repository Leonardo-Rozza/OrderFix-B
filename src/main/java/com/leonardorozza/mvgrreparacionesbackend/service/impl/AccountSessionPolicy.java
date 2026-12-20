package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.UnauthorizedException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.projection.AccountSessionSnapshot;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.AuthResponseDto;
import com.leonardorozza.mvgrreparacionesbackend.utils.jwt.JwtUtils;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureAccess;
import org.springframework.beans.factory.annotation.Autowired;
import java.time.Clock;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Emite una sesión desde identidad durable y credenciales actuales. Login y la emisión poscommit
 * de registro reutilizan esta política, sin recuperar la cuenta por un email histórico.
 */
@Service
public class AccountSessionPolicy {

    public static final String SESSION_EXPIRED_CODE = "SESION_VENCIDA";
    private static final Runnable NO_CHECKPOINT = () -> { };
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtils jwtUtils;
    private final Clock clock;

    @Autowired
    public AccountSessionPolicy(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtUtils jwtUtils, Clock clock) {
        this.userRepository = Objects.requireNonNull(userRepository);
        this.passwordEncoder = Objects.requireNonNull(passwordEncoder);
        this.jwtUtils = Objects.requireNonNull(jwtUtils);
        this.clock = Objects.requireNonNull(clock);
    }

    public AccountSessionPolicy(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtUtils jwtUtils) {
        this(userRepository, passwordEncoder, jwtUtils, Clock.systemUTC());
    }

    /**
     * El llamador de registro debe haber confirmado el alta. La transacción propia evita reutilizar
     * entidades del llamador o leer sus cambios pendientes; no escribe ni envía email.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED,
            readOnly = true)
    public AuthResponseDto issueSession(Long userId, Long tallerId, String password) {
        return issueInCurrentTransaction(userId, tallerId, password, NO_CHECKPOINT);
    }

    /**
     * Session for an account whose identity Google just proved (no password involved). Every other
     * check is the one the password login applies: active user, active workshop, closure, role,
     * revocation counter.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED,
            readOnly = true)
    public AuthResponseDto issueFederatedSession(Long userId, Long tallerId) {
        if (userId == null || userId <= 0 || tallerId == null || tallerId <= 0) {
            throw rejected();
        }
        AccountSessionSnapshot account = userRepository.findSessionSnapshotByIdAndTallerId(userId, tallerId)
                .orElseThrow(AccountSessionPolicy::rejected);
        if (!usable(account, userId, tallerId)) {
            throw rejected();
        }
        AuthenticatedUserPrincipal principal = AuthenticatedUserPrincipal.fromSnapshot(account, clock.instant());
        if (!principal.isEnabled()) throw rejected();
        String token = jwtUtils.generateToken(principal, principal.getTallerId());
        return new AuthResponseDto(token, "Bearer", principal.getUsername(), principal.isEmailVerificado());
    }

    /** True when the account may hold a session at all (active, workshop open, role known); credentials aside. */
    public boolean canHoldSession(AccountSessionSnapshot account) {
        return account != null && usable(account, account.userId(), account.tallerId());
    }

    /** The bounded issuer owns the transaction and the check after its completion and cleanup. */
    AuthResponseDto issueInCurrentTransaction(Long userId, Long tallerId, String password, Runnable checkpoint) {
        Objects.requireNonNull(checkpoint, "checkpoint").run();
        if (userId == null || userId <= 0 || tallerId == null || tallerId <= 0
                || password == null || password.isBlank()) {
            throw rejected();
        }

        AccountSessionSnapshot account = checked(checkpoint,
                () -> userRepository.findSessionSnapshotByIdAndTallerId(userId, tallerId))
                .orElseThrow(AccountSessionPolicy::rejected);
        if (!usable(account, userId, tallerId) || account.password() == null || account.password().isBlank()) {
            throw rejected();
        }
        if (!checked(checkpoint, () -> passwordEncoder.matches(password, account.password()))) {
            throw rejected();
        }

        // BCrypt and token generation must not carry a restricted login beyond the grace deadline.
        AuthenticatedUserPrincipal principal = AuthenticatedUserPrincipal.fromSnapshot(account, clock.instant());
        if (!principal.isEnabled()) throw rejected();
        String token = checked(checkpoint, () -> jwtUtils.generateToken(principal, principal.getTallerId()));
        if (WorkshopClosureAccess.modeFromSnapshot(account, clock.instant()) == WorkshopClosureAccess.Mode.DENIED) throw rejected();
        return new AuthResponseDto(token, "Bearer", principal.getUsername(), principal.isEmailVerificado());
    }

    /**
     * Renews a live session: same checks as {@link #issueSession} except the password (the bearer
     * token already proves it). Keeps {@code sid} and {@code auth_time}; the new expiry is capped by
     * {@code auth_time + max-lifetime}. A session past that cap answers {@code SESION_VENCIDA}.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED,
            readOnly = true)
    public AuthResponseDto refreshSession(Long userId, Long tallerId, String accessToken) {
        if (userId == null || userId <= 0 || tallerId == null || tallerId <= 0
                || accessToken == null || accessToken.isBlank()) {
            throw expiredSession();
        }
        final DecodedJWT current;
        try {
            current = jwtUtils.verifyToken(accessToken);
        } catch (JWTVerificationException | IllegalArgumentException invalid) {
            throw expiredSession();
        }
        String sessionId = jwtUtils.sessionId(current);
        Instant authTime = jwtUtils.authTime(current);
        Instant now = clock.instant();
        if (sessionId == null || sessionId.isBlank() || authTime == null
                // exp is already enforced by verifyToken, with the same clock-skew leeway as the filter.
                || !now.isBefore(authTime.plus(jwtUtils.getMaxLifetime()))) {
            throw expiredSession();
        }

        AccountSessionSnapshot account = userRepository.findSessionSnapshotByIdAndTallerId(userId, tallerId)
                .orElseThrow(AccountSessionPolicy::expiredSession);
        if (!usable(account, userId, tallerId) || !account.email().equals(current.getSubject())
                || !Objects.equals(jwtUtils.tokenVersion(current), account.tokenVersion())) {
            throw expiredSession();
        }
        AuthenticatedUserPrincipal principal = AuthenticatedUserPrincipal.fromSnapshot(account, now);
        if (!principal.isEnabled()) throw expiredSession();
        String token = jwtUtils.generateToken(principal, principal.getTallerId(), sessionId, authTime);
        return new AuthResponseDto(token, "Bearer", principal.getUsername(), principal.isEmailVerificado());
    }

    private boolean usable(AccountSessionSnapshot account, Long userId, Long tallerId) {
        return Objects.equals(userId, account.userId()) && account.tallerId() != null
                && Objects.equals(tallerId, account.tallerId())
                && Boolean.TRUE.equals(account.active())
                && WorkshopClosureAccess.modeFromSnapshot(account, clock.instant()) != WorkshopClosureAccess.Mode.DENIED
                && account.role() != null && account.tokenVersion() >= 0
                && account.email() != null && !account.email().isBlank();
    }

    private static <T> T checked(Runnable checkpoint, Supplier<T> operation) {
        checkpoint.run();
        final T result;
        try {
            result = operation.get();
        } catch (RuntimeException primary) {
            try {
                checkpoint.run();
            } catch (RuntimeException unavailable) {
                if (unavailable != primary) unavailable.addSuppressed(primary);
                throw unavailable;
            }
            throw primary;
        }
        // Keep this outside the operation's catch: a failed postcheck is not checked twice.
        checkpoint.run();
        return result;
    }

    private static UnauthorizedException expiredSession() {
        return new UnauthorizedException(SESSION_EXPIRED_CODE, "La sesión venció. Iniciá sesión nuevamente.");
    }

    private static BadCredentialsException rejected() {
        return new BadCredentialsException("Usuario o contraseña incorrectos");
    }
}
