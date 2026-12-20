package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.auth0.jwk.JwkProvider;
import com.auth0.jwk.JwkProviderBuilder;
import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.auth0.jwt.interfaces.Claim;
import com.auth0.jwt.interfaces.Verification;
import com.leonardorozza.mvgrreparacionesbackend.shared.EmailNormalizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.util.concurrent.TimeUnit;

/**
 * Verifies a Google ID token: RS256 signature against Google's published keys (cached, and rate limited so a
 * flood of unknown key ids cannot hammer Google), issuer, audience (our client ID), expiry and issue time
 * with a small leeway, and an email Google marks as verified. Every failure is the same opaque exception;
 * the token is never logged.
 */
@Component
public class JwksGoogleTokenVerifier implements GoogleTokenVerifier {

    static final String JWKS_URL = "https://www.googleapis.com/oauth2/v3/certs";
    private static final Logger LOG = LoggerFactory.getLogger(JwksGoogleTokenVerifier.class);
    private static final int MAX_TOKEN_LENGTH = 4096;
    private static final long LEEWAY_SECONDS = 60;

    /** Resolves the public key of a signing key id. */
    @FunctionalInterface
    interface KeyResolver {
        RSAPublicKey resolve(String keyId) throws Exception;
    }

    private final KeyResolver keys;
    private final String clientId;
    private final Clock clock;

    @Autowired
    public JwksGoogleTokenVerifier(GoogleAuthProperties properties, Clock clock) {
        this(googleKeys(), properties.getClientId(), clock);
    }

    JwksGoogleTokenVerifier(KeyResolver keys, String clientId, Clock clock) {
        this.keys = keys;
        this.clientId = clientId;
        this.clock = clock;
    }

    private static KeyResolver googleKeys() {
        try {
            JwkProvider provider = new JwkProviderBuilder(URI.create(JWKS_URL).toURL())
                    .cached(10, 24, TimeUnit.HOURS)
                    .rateLimited(10, 1, TimeUnit.MINUTES)
                    .timeouts(3_000, 3_000)
                    .build();
            return keyId -> (RSAPublicKey) provider.get(keyId).getPublicKey();
        } catch (java.net.MalformedURLException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @Override
    public GoogleIdentity verify(String credential) {
        try {
            if (credential == null || credential.isBlank() || credential.length() > MAX_TOKEN_LENGTH) {
                throw new GoogleCredentialInvalidException();
            }
            DecodedJWT unverified = JWT.decode(credential);
            String keyId = unverified.getKeyId();
            if (keyId == null || keyId.isBlank()) throw new GoogleCredentialInvalidException();
            RSAPublicKey key = keys.resolve(keyId);

            Verification rules = JWT.require(Algorithm.RSA256(key, null))
                    .withIssuer("https://accounts.google.com", "accounts.google.com")
                    .withAudience(clientId)
                    .acceptLeeway(LEEWAY_SECONDS);
            JWTVerifier verifier = ((com.auth0.jwt.JWTVerifier.BaseVerification) rules).build(clock);
            DecodedJWT token = verifier.verify(credential);

            // java-jwt only checks iat when present; Google always sends it, so a token without it is not Google's.
            if (token.getIssuedAtAsInstant() == null) throw new GoogleCredentialInvalidException();
            String sub = token.getSubject();
            String email = EmailNormalizer.normalize(token.getClaim("email").asString());
            if (sub == null || sub.isBlank() || email == null || email.isBlank() || !emailVerified(token.getClaim("email_verified"))) {
                throw new GoogleCredentialInvalidException();
            }
            return new GoogleIdentity(sub, email, token.getClaim("name").asString(), token.getIssuedAtAsInstant());
        } catch (GoogleCredentialInvalidException invalid) {
            LOG.debug("Credencial de Google rechazada.");
            throw invalid;
        } catch (Exception failure) {
            // Signature, claims, malformed input, or Google's keys unreachable: all end the same way, with no detail.
            LOG.warn("No se pudo verificar la credencial de Google ({}).", failure.getClass().getSimpleName());
            throw new GoogleCredentialInvalidException();
        }
    }

    /** Google sends a boolean; some libraries historically stringified it. Anything else is not verified. */
    private static boolean emailVerified(Claim claim) {
        if (claim == null || claim.isMissing() || claim.isNull()) return false;
        Boolean asBoolean = claim.asBoolean();
        if (asBoolean != null) return asBoolean;
        return "true".equals(claim.asString());
    }
}
