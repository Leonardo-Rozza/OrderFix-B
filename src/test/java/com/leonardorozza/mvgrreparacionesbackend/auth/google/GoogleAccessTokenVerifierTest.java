package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Talks to a loopback stub of Google's tokeninfo and userinfo endpoints; no real network. */
class GoogleAccessTokenVerifierTest {

    private static final String CLIENT_ID = "test-client.apps.googleusercontent.com";
    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    private HttpServer server;
    private final List<String> tokeninfoBodies = new ArrayList<>();
    private final List<String> userinfoAuthorization = new ArrayList<>();
    private final List<String> tokeninfoQueries = new ArrayList<>();
    private final AtomicInteger userinfoCalls = new AtomicInteger();
    private volatile int tokeninfoStatus = 200;
    private volatile String tokeninfoJson;
    private volatile int userinfoStatus = 200;
    private volatile String userinfoJson;
    private volatile long userinfoDelayMillis = 0;
    private GoogleAccessTokenVerifier verifier;

    @BeforeEach
    void start() throws IOException {
        tokeninfoJson = tokeninfo(CLIENT_ID, "1234567890", "openid https://www.googleapis.com/auth/userinfo.email", 3590);
        userinfoJson = userinfo("1234567890", "Ana@Taller.test", true, "Ana Titular");
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/tokeninfo", exchange -> {
            tokeninfoQueries.add(String.valueOf(exchange.getRequestURI().getRawQuery()));
            tokeninfoBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            reply(exchange, tokeninfoStatus, tokeninfoJson);
        });
        server.createContext("/userinfo", exchange -> {
            userinfoCalls.incrementAndGet();
            userinfoAuthorization.add(exchange.getRequestHeaders().getFirst("Authorization"));
            if (userinfoDelayMillis > 0) sleep(userinfoDelayMillis);
            reply(exchange, userinfoStatus, userinfoJson);
        });
        server.start();
        verifier = verifier(Duration.ofSeconds(5));
    }

    @AfterEach
    void stop() { server.stop(0); }

    private GoogleAccessTokenVerifier verifier(Duration readTimeout) {
        GoogleAuthProperties properties = new GoogleAuthProperties();
        properties.setEnabled(true);
        properties.setClientId(CLIENT_ID);
        String origin = "http://127.0.0.1:" + server.getAddress().getPort();
        properties.setTokeninfoUrl(origin + "/tokeninfo");
        properties.setUserinfoUrl(origin + "/userinfo");
        properties.setReadTimeout(readTimeout);
        return new GoogleAccessTokenVerifier(properties, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static String tokeninfo(String aud, String sub, String scope, long expiresIn) {
        String subField = sub == null ? "" : "\"sub\":\"" + sub + "\",";
        return "{\"aud\":\"" + aud + "\",\"azp\":\"" + aud + "\"," + subField + "\"scope\":\"" + scope
                + "\",\"expires_in\":\"" + expiresIn + "\",\"exp\":\"" + (NOW.getEpochSecond() + expiresIn) + "\"}";
    }

    private static String userinfo(String sub, String email, Object verified, String name) {
        return "{\"sub\":\"" + sub + "\",\"email\":\"" + email + "\",\"email_verified\":" + verified
                + (name == null ? "" : ",\"name\":\"" + name + "\"") + "}";
    }

    private static void reply(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static void sleep(long millis) {
        try { Thread.sleep(millis); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    @Test
    void acceptsAValidTokenAndReturnsTheIdentity() {
        GoogleIdentity identity = verifier.verify("tok-123");

        assertThat(identity.sub()).isEqualTo("1234567890");
        assertThat(identity.email()).isEqualTo("ana@taller.test");
        assertThat(identity.name()).isEqualTo("Ana Titular");
        assertThat(identity.expiresAt()).isEqualTo(NOW.plusSeconds(3590));
    }

    @Test
    void sendsTheTokenInAFormBodyAndABearerHeaderNeverInTheUrl() {
        verifier.verify("tok-123");

        assertThat(tokeninfoBodies).containsExactly("access_token=tok-123");
        assertThat(tokeninfoQueries).containsExactly("null");
        assertThat(userinfoAuthorization).containsExactly("Bearer tok-123");
    }

    @Test
    void rejectsATokenIssuedToAnotherClient() {
        tokeninfoJson = tokeninfo("other-client.apps.googleusercontent.com", "1234567890", "openid email", 3000);
        assertInvalid("tok");
        assertThat(userinfoCalls).hasValue(0);
    }

    @Test
    void rejectsAForeignAuthorizedParty() {
        tokeninfoJson = tokeninfoJson.replace("\"azp\":\"" + CLIENT_ID + "\"", "\"azp\":\"evil.apps.googleusercontent.com\"");
        assertInvalid("tok");
    }

    @Test
    void acceptsATokenWithoutAuthorizedParty() {
        tokeninfoJson = tokeninfoJson.replace("\"azp\":\"" + CLIENT_ID + "\",", "");
        assertThat(verifier.verify("tok").sub()).isEqualTo("1234567890");
    }

    @Test
    void rejectsAnEmailGoogleHasNotVerified() {
        userinfoJson = userinfo("1234567890", "ana@taller.test", false, "Ana");
        assertInvalid("tok");
    }

    @Test
    void rejectsAMissingEmailVerifiedClaimOrAStringifiedOne() {
        userinfoJson = userinfo("1234567890", "ana@taller.test", "\"true\"", "Ana");
        assertInvalid("tok");
        userinfoJson = "{\"sub\":\"1234567890\",\"email\":\"ana@taller.test\"}";
        assertInvalid("tok");
    }

    @Test
    void rejectsAMissingEmail() {
        userinfoJson = "{\"sub\":\"1234567890\",\"email_verified\":true}";
        assertInvalid("tok");
    }

    @Test
    void rejectsASubjectThatDiffersBetweenTokeninfoAndUserinfo() {
        userinfoJson = userinfo("someone-else", "ana@taller.test", true, "Ana");
        assertInvalid("tok");
    }

    @Test
    void acceptsAMissingSubInTokeninfoAndUsesUserinfoSub() {
        tokeninfoJson = tokeninfo(CLIENT_ID, null, "openid email", 3000);
        assertThat(verifier.verify("tok").sub()).isEqualTo("1234567890");
    }

    @Test
    void rejectsATokenWithoutTheOpenidOrEmailScope() {
        tokeninfoJson = tokeninfo(CLIENT_ID, "1234567890", "openid", 3000);
        assertInvalid("tok");
        tokeninfoJson = tokeninfo(CLIENT_ID, "1234567890", "email profile", 3000);
        assertInvalid("tok");
    }

    @Test
    void acceptsEitherEmailScopeSpelling() {
        tokeninfoJson = tokeninfo(CLIENT_ID, "1234567890", "openid email profile", 3000);
        assertThat(verifier.verify("tok").sub()).isEqualTo("1234567890");
    }

    @Test
    void rejectsAnExpiredToken() {
        tokeninfoJson = tokeninfo(CLIENT_ID, "1234567890", "openid email", 0);
        assertInvalid("tok");
    }

    @Test
    void treatsAFourHundredFromTokeninfoAsAnInvalidToken() {
        tokeninfoStatus = 400;
        tokeninfoJson = "{\"error_description\":\"Invalid Value\"}";
        assertInvalid("tok");
        assertThat(userinfoCalls).hasValue(0);
    }

    @Test
    void treatsAFourOhOneFromUserinfoAsAnInvalidToken() {
        userinfoStatus = 401;
        userinfoJson = "{}";
        assertInvalid("tok");
    }

    @Test
    void rejectsABlankOrOversizedTokenWithoutCallingGoogle() {
        assertInvalid(" ");
        assertInvalid(null);
        assertInvalid("x".repeat(4097));
        assertThat(tokeninfoBodies).isEmpty();
    }

    @Test
    void rejectsAMalformedResponseBody() {
        tokeninfoJson = "<html>not json</html>";
        assertInvalid("tok");
    }

    @Test
    void aFiveHundredFromTokeninfoMeansGoogleIsUnavailable() {
        tokeninfoStatus = 503;
        assertUnavailable("tok");
    }

    @Test
    void aFiveHundredFromUserinfoMeansGoogleIsUnavailable() {
        userinfoStatus = 500;
        assertUnavailable("tok");
    }

    @Test
    void aSlowGoogleMeansUnavailable() {
        verifier = verifier(Duration.ofMillis(300));
        userinfoDelayMillis = 1500;
        assertUnavailable("tok");
    }

    @Test
    void anUnreachableGoogleMeansUnavailable() {
        GoogleAccessTokenVerifier unreachable = verifier(Duration.ofSeconds(1));
        server.stop(0);
        assertThatThrownBy(() -> unreachable.verify("tok")).isInstanceOf(GoogleUnavailableException.class);
    }

    @Test
    void theUnavailableErrorIsStableAndHidesTheDetail() {
        assertThat(GoogleUnavailableException.CODE).isEqualTo("GOOGLE_NO_RESPONDE");
        assertThat(new GoogleUnavailableException().getMessage()).isEqualTo("Google no respondió. Probá de nuevo en un momento.");
    }

    @Test
    void usesTheExpirationFromExpiresInWhenExpIsMissing() {
        tokeninfoJson = tokeninfoJson.replaceAll(",\"exp\":\"\\d+\"", "");
        assertThat(verifier.verify("tok").expiresAt()).isEqualTo(NOW.plusSeconds(3590));
    }

    private void assertInvalid(String token) {
        assertThatThrownBy(() -> verifier.verify(token)).isInstanceOf(GoogleCredentialInvalidException.class);
    }

    private void assertUnavailable(String token) {
        assertThatThrownBy(() -> verifier.verify(token)).isInstanceOf(GoogleUnavailableException.class);
    }
}
