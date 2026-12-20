package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GoogleTokenVerifierTest {
    private static final String CLIENT_ID = "client-123.apps.googleusercontent.com";
    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");
    private static final String KID = "kid-1";

    private RSAPrivateKey privateKey;
    private RSAPublicKey publicKey;
    private JwksGoogleTokenVerifier verifier;

    @BeforeEach
    void keys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        privateKey = (RSAPrivateKey) pair.getPrivate();
        publicKey = (RSAPublicKey) pair.getPublic();
        verifier = new JwksGoogleTokenVerifier(kid -> {
            if (!KID.equals(kid)) throw new IllegalStateException("unknown kid");
            return publicKey;
        }, CLIENT_ID, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private com.auth0.jwt.JWTCreator.Builder valid() {
        return JWT.create().withKeyId(KID).withIssuer("https://accounts.google.com").withAudience(CLIENT_ID)
                .withSubject("1234567890").withClaim("email", "Owner@Example.com").withClaim("email_verified", true)
                .withClaim("name", "Owner Name")
                .withIssuedAt(NOW.minusSeconds(10)).withExpiresAt(NOW.plus(Duration.ofMinutes(50)));
    }

    private String sign(com.auth0.jwt.JWTCreator.Builder builder) {
        return builder.sign(Algorithm.RSA256(null, privateKey));
    }

    private void assertRejected(String token) {
        assertThatThrownBy(() -> verifier.verify(token)).isInstanceOf(GoogleCredentialInvalidException.class);
    }

    @Test
    void acceptsAValidTokenAndNormalizesTheEmail() {
        GoogleIdentity identity = verifier.verify(sign(valid()));
        assertThat(identity.sub()).isEqualTo("1234567890");
        assertThat(identity.email()).isEqualTo("owner@example.com");
        assertThat(identity.name()).isEqualTo("Owner Name");
    }

    @Test
    void acceptsTheBareAccountsGoogleIssuer() {
        assertThat(verifier.verify(sign(valid().withIssuer("accounts.google.com"))).sub()).isEqualTo("1234567890");
    }

    @Test
    void acceptsAMissingName() {
        assertThat(verifier.verify(sign(valid().withClaim("name", (String) null))).name()).isNull();
    }

    @Test
    void rejectsAnotherIssuer() {
        assertRejected(sign(valid().withIssuer("https://evil.example.com")));
    }

    @Test
    void rejectsAnotherAudience() {
        assertRejected(sign(valid().withAudience("someone-else.apps.googleusercontent.com")));
    }

    @Test
    void rejectsAnAudienceListThatOnlyContainsOurClientAlongsideOthersWithoutBeingTheTarget() {
        assertRejected(sign(valid().withAudience("other-1", "other-2")));
    }

    @Test
    void rejectsAnExpiredTokenBeyondTheLeeway() {
        assertRejected(sign(valid().withExpiresAt(NOW.minusSeconds(120))));
    }

    @Test
    void acceptsAnExpiredTokenInsideTheLeeway() {
        assertThat(verifier.verify(sign(valid().withExpiresAt(NOW.minusSeconds(20))))).isNotNull();
    }

    @Test
    void rejectsATokenIssuedInTheFuture() {
        assertRejected(sign(valid().withIssuedAt(NOW.plusSeconds(600))));
    }

    @Test
    void rejectsAnUnverifiedEmail() {
        assertRejected(sign(valid().withClaim("email_verified", false)));
    }

    @Test
    void rejectsAMissingEmailVerifiedClaim() {
        assertRejected(sign(valid().withClaim("email_verified", (Boolean) null)));
    }

    @Test
    void rejectsAMissingOrBlankEmail() {
        assertRejected(sign(valid().withClaim("email", (String) null)));
        assertRejected(sign(valid().withClaim("email", "  ")));
    }

    @Test
    void rejectsAMissingSubject() {
        assertRejected(sign(valid().withSubject(" ")));
        assertRejected(sign(valid().withSubject(null)));
    }

    @Test
    void rejectsATokenSignedWithAnotherKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        RSAPrivateKey other = (RSAPrivateKey) generator.generateKeyPair().getPrivate();
        assertRejected(valid().sign(Algorithm.RSA256(null, other)));
    }

    @Test
    void rejectsAnUnknownKeyId() {
        assertRejected(sign(valid().withKeyId("unknown")));
    }

    @Test
    void rejectsATokenWithoutKeyId() {
        assertRejected(sign(valid().withKeyId(null)));
    }

    @Test
    void rejectsAHmacTokenEvenIfSignedWithThePublicKeyBytes() {
        assertRejected(valid().sign(Algorithm.HMAC256(publicKey.getEncoded())));
    }

    @Test
    void rejectsAnUnsignedToken() {
        assertRejected(valid().sign(Algorithm.none()));
    }

    @Test
    void rejectsGarbageBlankAndOversizedInput() {
        assertRejected(null);
        assertRejected("");
        assertRejected("   ");
        assertRejected("not-a-jwt");
        assertRejected("a.b.c");
        assertRejected("x".repeat(5000));
    }

    @Test
    void aKeyProviderFailureIsAnInvalidCredentialNotAServerError() {
        JwksGoogleTokenVerifier failing = new JwksGoogleTokenVerifier(kid -> {
            throw new IllegalStateException("network down");
        }, CLIENT_ID, Clock.fixed(NOW, ZoneOffset.UTC));
        assertThatThrownBy(() -> failing.verify(sign(valid()))).isInstanceOf(GoogleCredentialInvalidException.class);
    }

    @Test
    void theExceptionNeverCarriesTheToken() {
        String token = sign(valid().withIssuer("https://evil.example.com"));
        assertThatThrownBy(() -> verifier.verify(token))
                .satisfies(error -> assertThat(String.valueOf(error.getMessage()) + error.getCause()).doesNotContain(token));
    }
}
