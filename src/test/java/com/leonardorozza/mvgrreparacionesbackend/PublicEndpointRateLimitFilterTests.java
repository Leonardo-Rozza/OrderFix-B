package com.leonardorozza.mvgrreparacionesbackend;

import com.leonardorozza.mvgrreparacionesbackend.config.filter.PublicEndpointRateLimitFilter;
import com.leonardorozza.mvgrreparacionesbackend.config.security.RateLimitProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class PublicEndpointRateLimitFilterTests {

    private PublicEndpointRateLimitFilter filter;

    @BeforeEach
    void setUp() {
        RateLimitProperties properties = new RateLimitProperties();
        properties.setLogin(new RateLimitProperties.Limit(2, Duration.ofMinutes(1)));
        filter = new PublicEndpointRateLimitFilter(
                properties,
                Clock.fixed(Instant.parse("2026-08-14T01:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void tercerLoginDeLaMismaIpEs429ConRetryAfter() throws Exception {
        assertThat(execute("10.0.0.1").getStatus()).isEqualTo(200);
        assertThat(execute("10.0.0.1").getStatus()).isEqualTo(200);

        MockHttpServletResponse limited = execute("10.0.0.1");
        assertThat(limited.getStatus()).isEqualTo(429);
        assertThat(limited.getHeader("Retry-After")).isEqualTo("60");
        assertThat(limited.getContentAsString()).contains("Demasiadas solicitudes");
    }

    @ParameterizedTest
    @CsvSource({"POST,/api/auth/%6Cogin", "POST,/api/%61uth/login", "POST,/api/auth/%72egister",
            "POST,/api/auth/%70assword/olvide", "GET,/api/%73eguimiento/ABCD2345",
            "POST,/api/pagos/%77ebhook", "GET,/api/legales/%64ocumentos", "POST,/api/cuenta/%62aja-acceso",
            "POST,/api/%73olicitudes"})
    void anEncodedPathReachesTheSameRouteSoItSpendsTheSameLimit(String method, String encoded) throws Exception {
        RateLimitProperties properties = new RateLimitProperties();
        var one = new RateLimitProperties.Limit(1, Duration.ofMinutes(1));
        properties.setLogin(one);
        properties.setRegister(one);
        properties.setAccountRecovery(one);
        properties.setPublicTrackingRead(one);
        properties.setMercadoPagoWebhook(one);
        properties.setConsumerRequest(one);
        var target = new PublicEndpointRateLimitFilter(properties, new MutableClock());
        String plain = java.net.URLDecoder.decode(encoded, java.nio.charset.StandardCharsets.UTF_8);

        assertThat(run(target, request(method, plain, "10.0.8.1")).getStatus()).isEqualTo(200);
        assertThat(run(target, request(method, encoded, "10.0.8.1")).getStatus()).isEqualTo(429);
    }

    @Test
    void googleSignInHasItsOwnLimitPerIpAndDoesNotShareTheLoginBucket() throws Exception {
        RateLimitProperties properties = new RateLimitProperties();
        properties.setGoogle(new RateLimitProperties.Limit(2, Duration.ofMinutes(1)));
        properties.setLogin(new RateLimitProperties.Limit(1, Duration.ofMinutes(1)));
        var target = new PublicEndpointRateLimitFilter(properties, new MutableClock());

        assertThat(run(target, request("POST", "/api/auth/google", "10.0.9.1")).getStatus()).isEqualTo(200);
        assertThat(run(target, request("POST", "/api/auth/google", "10.0.9.1")).getStatus()).isEqualTo(200);
        var limited = run(target, request("POST", "/api/auth/google", "10.0.9.1"));
        assertThat(limited.getStatus()).isEqualTo(429);
        assertThat(limited.getHeader("Retry-After")).isEqualTo("60");
        assertThat(run(target, request("POST", "/api/auth/google", "10.0.9.2")).getStatus()).isEqualTo(200);
        assertThat(run(target, request("POST", "/api/auth/login", "10.0.9.1")).getStatus()).isEqualTo(200);
    }

    @Test
    void limitesSeAislanPorIpYNoConfianForwardedPorDefecto() throws Exception {
        execute("10.0.0.1", "198.51.100.1");
        execute("10.0.0.1", "198.51.100.2");
        assertThat(execute("10.0.0.1", "198.51.100.3").getStatus()).isEqualTo(429);

        assertThat(execute("10.0.0.2", "198.51.100.1").getStatus()).isEqualTo(200);
    }

    @Test
    void windowExpiresAtTheExactBoundaryAndRetryAfterRoundsUp() throws Exception {
        RateLimitProperties properties = new RateLimitProperties();
        properties.setLogin(new RateLimitProperties.Limit(1, Duration.ofMinutes(1)));
        MutableClock clock = new MutableClock();
        var target = new PublicEndpointRateLimitFilter(properties, clock);
        assertThat(run(target, request("POST", "/api/auth/login", "10.0.5.1")).getStatus()).isEqualTo(200);
        clock.advance(Duration.ofMillis(59_999));
        var limited = run(target, request("POST", "/api/auth/login", "10.0.5.1"));
        assertThat(limited.getStatus()).isEqualTo(429);
        assertThat(limited.getHeader("Retry-After")).isEqualTo("1");
        clock.advance(Duration.ofMillis(1));
        var next = run(target, request("POST", "/api/auth/login", "10.0.5.1"));
        assertThat(next.getStatus()).isEqualTo(200);
        assertThat(next.getHeader("Retry-After")).isNull();
    }

    @Test
    void cleanupKeepsTheLongestConfiguredWindowUntilItsOwnDeadline() throws Exception {
        RateLimitProperties properties = new RateLimitProperties();
        // Public consent documents share the tracking-read limit.
        properties.setPublicTrackingRead(new RateLimitProperties.Limit(1, Duration.ofDays(1)));
        MutableClock clock = new MutableClock();
        var target = new PublicEndpointRateLimitFilter(properties, clock);
        String path = "/api/legales/documentos";
        run(target, request("GET", path, "10.0.6.1"));
        clock.advance(Duration.ofHours(3));
        for (int index = 0; index < 999; index++) {
            run(target, request("GET", path, "cleanup-fixture-" + index));
        }
        var stillLimited = run(target, request("GET", path, "10.0.6.1"));
        assertThat(stillLimited.getStatus()).isEqualTo(429);
        assertThat(stillLimited.getHeader("Retry-After")).isEqualTo("75600");
    }

    @Test
    void forwardedForIsHonoredOnlyFromATrustedProxyCidr() throws Exception {
        for (boolean trusted : new boolean[]{false, true}) {
            RateLimitProperties properties = new RateLimitProperties();
            if (trusted) properties.setTrustedProxyCidrs(java.util.List.of("10.0.7.0/24"));
            properties.setLogin(new RateLimitProperties.Limit(1, Duration.ofMinutes(1)));
            var target = new PublicEndpointRateLimitFilter(properties, new MutableClock());
            for (int index = 0; index < 2; index++) {
                MockHttpServletRequest request = request("POST", "/api/auth/login", "10.0.7.3");
                request.addHeader("X-Forwarded-For", "192.0.2.1, 198.51.100." + index + ", 10.0.7.9");
                assertThat(run(target, request).getStatus()).isEqualTo(index == 0 || trusted ? 200 : 429);
            }
        }
    }

    @Test
    void theGlobalSwitchDisablesEveryPolicy() throws Exception {
        RateLimitProperties properties = new RateLimitProperties();
        properties.setEnabled(false);
        properties.setLogin(new RateLimitProperties.Limit(1, Duration.ofMinutes(1)));
        var target = new PublicEndpointRateLimitFilter(properties, new MutableClock());
        for (int attempt = 0; attempt < 3; attempt++) {
            var login = run(target, request("POST", "/api/auth/login", "10.0.8.1"));
            assertThat(login.getStatus()).isEqualTo(200);
            assertThat(login.getHeader("X-RateLimit-Limit")).isNull();
            assertThat(run(target, request("GET", "/api/legales/documentos", "10.0.8.1"))
                    .getHeader("X-RateLimit-Limit")).isNull();
        }
    }

    private static MockHttpServletRequest request(String method, String path, String address) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setRemoteAddr(address);
        return request;
    }

    @Test
    void personalExitUsesItsOwnExactAccountQuotaAndNeverCachesResponses() throws Exception {
        RateLimitProperties properties = new RateLimitProperties();
        properties.setAccountRecovery(new RateLimitProperties.Limit(2, Duration.ofMinutes(1)));
        MutableClock clock = new MutableClock();
        var target = new PublicEndpointRateLimitFilter(properties, clock);
        String path = "/api/cuenta/baja-acceso";
        for (String other : new String[]{path + "/", path + "/extra", path + "-extra"}) {
            assertThat(run(target, request("POST", other, "10.0.4.1"))
                    .getHeader("X-RateLimit-Limit")).isNull();
        }
        assertThat(run(target, request("GET", path, "10.0.4.1")).getHeader("X-RateLimit-Limit")).isNull();
        assertThat(run(target, request("POST", "/api/auth/password/reset", "10.0.4.1"))
                .getHeader("X-RateLimit-Remaining")).isEqualTo("1");
        var first = run(target, request("POST", path, "10.0.4.1"));
        assertThat(first.getHeader("X-RateLimit-Remaining")).isEqualTo("1");
        assertThat(first.getHeader("Cache-Control")).isEqualTo("private, no-store");
        var contextual = request("POST", "/ordenfix" + path, "10.0.4.1");
        contextual.setContextPath("/ordenfix");
        assertThat(run(target, contextual).getHeader("X-RateLimit-Remaining")).isEqualTo("0");
        var rejected = run(target, request("POST", path, "10.0.4.1"));
        assertThat(rejected.getStatus()).isEqualTo(429);
        assertThat(rejected.getHeader("Retry-After")).isEqualTo("60");
        assertThat(rejected.getHeader("Cache-Control")).isEqualTo("private, no-store");
        assertThat(run(target, request("POST", path, "10.0.4.2")).getStatus()).isEqualTo(200);
        clock.advance(Duration.ofMinutes(1));
        assertThat(run(target, request("POST", path, "10.0.4.1")).getStatus()).isEqualTo(200);
    }

    @Test
    void invitationAcceptanceAndPasswordChangeShareTheAccountQuota() throws Exception {
        RateLimitProperties properties = new RateLimitProperties();
        properties.setAccountRecovery(new RateLimitProperties.Limit(2, Duration.ofMinutes(1)));
        var target = new PublicEndpointRateLimitFilter(properties, new MutableClock());

        assertThat(run(target, request("POST", "/api/auth/invitacion/aceptar", "10.0.5.1")).getStatus()).isEqualTo(200);
        assertThat(run(target, request("POST", "/api/cuenta/password", "10.0.5.1")).getStatus()).isEqualTo(200);
        assertThat(run(target, request("POST", "/api/auth/invitacion/aceptar", "10.0.5.1")).getStatus()).isEqualTo(429);
        assertThat(run(target, request("GET", "/api/cuenta/password", "10.0.5.1")).getHeader("X-RateLimit-Limit")).isNull();
    }

    private static MockHttpServletResponse run(PublicEndpointRateLimitFilter target, MockHttpServletRequest request)
            throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        target.doFilter(request, response, new MockFilterChain());
        return response;
    }

    @Test
    void anIpv6NetworkSharesOneLimitWhicheverAddressItUses() throws Exception {
        int status = 0;
        for (int index = 1; index <= 11; index++) status = execute("2001:db8:1:2::" + index).getStatus();
        assertThat(status).isEqualTo(429);
        assertThat(execute("2001:db8:1:3::1").getStatus()).isEqualTo(200);
    }

    private static final class MutableClock extends Clock {
        private Instant current = Instant.parse("2026-09-05T00:00:00Z");

        void advance(Duration duration) { current = current.plus(duration); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(current, zone); }
        @Override public Instant instant() { return current; }
    }

    private MockHttpServletResponse execute(String remoteAddress) throws Exception {
        return execute(remoteAddress, null);
    }

    private MockHttpServletResponse execute(String remoteAddress, String forwardedFor) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.setRemoteAddr(remoteAddress);
        if (forwardedFor != null) {
            request.addHeader("X-Forwarded-For", forwardedFor);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
