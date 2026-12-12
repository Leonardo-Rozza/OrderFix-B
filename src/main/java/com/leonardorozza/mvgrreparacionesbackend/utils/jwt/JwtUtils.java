package com.leonardorozza.mvgrreparacionesbackend.utils.jwt;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Component
public class JwtUtils {

    private static final int MIN_SECRET_BYTES = 32;
    private static final long MAX_CLOCK_SKEW_SECONDS = 300;
    private static final String TALLER_ID_CLAIM = "tallerId";
    private static final String TOKEN_VERSION_CLAIM = "tokenVersion";
    /** Identificador estable de la sesión: se crea al iniciar sesión y se conserva al renovar. */
    public static final String SESSION_ID_CLAIM = "sid";
    /** Instante del inicio de sesión (epoch seconds): se conserva al renovar y acota la vida total. */
    public static final String AUTH_TIME_CLAIM = "auth_time";

    private final Duration idleTimeout;
    private final Duration maxLifetime;
    private final String issuer;
    private final String audience;
    private final Algorithm algorithm;
    private final JWTVerifier verifier;

    public JwtUtils(
            @Value("${security.jwt.secret}") String jwtSecret,
            @Value("${security.session.idle-timeout}") Duration idleTimeout,
            @Value("${security.session.max-lifetime}") Duration maxLifetime,
            @Value("${security.jwt.issuer}") String issuer,
            @Value("${security.jwt.audience:ordenfix-api}") String audience,
            @Value("${security.jwt.clock-skew-seconds:30}") long clockSkewSeconds) {
        validateConfiguration(jwtSecret, idleTimeout, maxLifetime, issuer, audience, clockSkewSeconds);
        this.idleTimeout = idleTimeout;
        this.maxLifetime = maxLifetime;
        this.issuer = issuer.trim();
        this.audience = audience.trim();
        this.algorithm = Algorithm.HMAC256(jwtSecret);
        this.verifier = JWT.require(algorithm)
                .withIssuer(this.issuer)
                .withAudience(this.audience)
                .withClaimPresence("sub")
                .withClaimPresence("exp")
                .withClaimPresence("iat")
                .withClaimPresence("nbf")
                .withClaimPresence("jti")
                .withClaimPresence("role")
                .withClaimPresence(TALLER_ID_CLAIM)
                .withClaimPresence(TOKEN_VERSION_CLAIM)
                .withClaimPresence(SESSION_ID_CLAIM)
                .withClaimPresence(AUTH_TIME_CLAIM)
                .acceptLeeway(clockSkewSeconds)
                .build();
    }

    /** Máxima vida total de una sesión, contada desde {@code auth_time}. */
    public Duration getMaxLifetime() {
        return maxLifetime;
    }

    /** Inicia una sesión nueva: identificador aleatorio y {@code auth_time} actual. */
    public String generateToken(UserDetails userDetails, Long tallerId) {
        return generateToken(userDetails, tallerId, UUID.randomUUID().toString(), Instant.now());
    }

    /**
     * Genera un access token con el contrato completo. Cuando el principal proviene de la base,
     * verifica que el tenant recibido coincida y toma de allí la versión de revocación. El
     * vencimiento es {@code min(ahora + inactividad, authTime + vida máxima)}; al renovar se
     * reutilizan {@code sessionId} y {@code authTime} del token anterior.
     */
    public String generateToken(UserDetails userDetails, Long tallerId, String sessionId, Instant authTime) {
        if (sessionId == null || sessionId.isBlank() || authTime == null) {
            throw new IllegalStateException("La sesión requiere identificador e instante de autenticación");
        }
        long tokenVersion = 0L;
        if (userDetails instanceof AuthenticatedUserPrincipal principal) {
            if (!Objects.equals(principal.getTallerId(), tallerId)) {
                throw new IllegalStateException("El tenant autenticado no coincide con el solicitado");
            }
            tokenVersion = principal.getTokenVersion();
        }
        if (tallerId == null) {
            throw new IllegalStateException("El usuario autenticado no tiene tenant");
        }

        String role = userDetails.getAuthorities().stream()
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("El usuario autenticado no tiene rol"))
                .getAuthority();
        Instant now = Instant.now();
        Instant idleExpiry = now.plus(idleTimeout);
        Instant hardExpiry = authTime.plus(maxLifetime);

        return JWT.create()
                .withIssuer(issuer)
                .withAudience(audience)
                .withSubject(userDetails.getUsername())
                .withClaim("role", role)
                .withClaim(TALLER_ID_CLAIM, tallerId)
                .withClaim(TOKEN_VERSION_CLAIM, tokenVersion)
                .withClaim(SESSION_ID_CLAIM, sessionId)
                .withClaim(AUTH_TIME_CLAIM, authTime.getEpochSecond())
                .withIssuedAt(now)
                .withNotBefore(now)
                .withJWTId(UUID.randomUUID().toString())
                .withExpiresAt(idleExpiry.isBefore(hardExpiry) ? idleExpiry : hardExpiry)
                .sign(algorithm);
    }

    /** Identificador de sesión del token ya verificado. */
    public String sessionId(DecodedJWT decoded) {
        return decoded.getClaim(SESSION_ID_CLAIM).asString();
    }

    /** Versión de credenciales del token ya verificado. */
    public Long tokenVersion(DecodedJWT decoded) {
        return decoded.getClaim(TOKEN_VERSION_CLAIM).asLong();
    }

    /** Instante de inicio de sesión del token ya verificado, o {@code null} si no es numérico. */
    public Instant authTime(DecodedJWT decoded) {
        Long seconds = decoded.getClaim(AUTH_TIME_CLAIM).asLong();
        return seconds == null ? null : Instant.ofEpochSecond(seconds);
    }

    public DecodedJWT verifyToken(String token) {
        return verifier.verify(token);
    }

    public String extractUsername(String token) {
        return verifyToken(token).getSubject();
    }

    public Long extractTallerId(String token) {
        return verifyToken(token).getClaim(TALLER_ID_CLAIM).asLong();
    }

    /** Valida criptografía y, para el principal productivo, tenant y versión contra la base. */
    public boolean validateToken(String token, UserDetails userDetails) {
        try {
            DecodedJWT decoded = verifyToken(token);
            if (userDetails instanceof AuthenticatedUserPrincipal principal) {
                return validateToken(decoded, principal);
            }
            return decoded.getSubject().equals(userDetails.getUsername()) && userDetails.isEnabled();
        } catch (JWTVerificationException | IllegalArgumentException ex) {
            return false;
        }
    }

    public boolean validateToken(DecodedJWT decoded, AuthenticatedUserPrincipal principal) {
        Long claimedTallerId = decoded.getClaim(TALLER_ID_CLAIM).asLong();
        Long claimedTokenVersion = decoded.getClaim(TOKEN_VERSION_CLAIM).asLong();
        return principal.isEnabled()
                && decoded.getSubject().equals(principal.getUsername())
                && Objects.equals(claimedTallerId, principal.getTallerId())
                && claimedTokenVersion != null
                && claimedTokenVersion == principal.getTokenVersion();
    }

    private static void validateConfiguration(
            String jwtSecret,
            Duration idleTimeout,
            Duration maxLifetime,
            String issuer,
            String audience,
            long clockSkewSeconds) {
        if (jwtSecret == null
                || jwtSecret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("security.jwt.secret debe tener al menos 32 bytes");
        }
        if (issuer == null || issuer.isBlank()) {
            throw new IllegalStateException("security.jwt.issuer es obligatorio");
        }
        if (audience == null || audience.isBlank()) {
            throw new IllegalStateException("security.jwt.audience es obligatorio");
        }
        if (idleTimeout == null || idleTimeout.isZero() || idleTimeout.isNegative()) {
            throw new IllegalStateException("security.session.idle-timeout debe ser positivo");
        }
        if (maxLifetime == null || maxLifetime.isZero() || maxLifetime.isNegative()) {
            throw new IllegalStateException("security.session.max-lifetime debe ser positivo");
        }
        if (idleTimeout.compareTo(maxLifetime) > 0) {
            throw new IllegalStateException(
                    "security.session.idle-timeout no puede superar a security.session.max-lifetime");
        }
        if (clockSkewSeconds < 0 || clockSkewSeconds > MAX_CLOCK_SKEW_SECONDS) {
            throw new IllegalStateException(
                    "security.jwt.clock-skew-seconds debe estar entre 0 y 300");
        }
    }
}
