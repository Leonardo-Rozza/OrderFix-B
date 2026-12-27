package com.leonardorozza.mvgrreparacionesbackend.config.filter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EdgeFilterTest {

    private static final String SECRET = "synthetic-edge-secret-for-tests-0001";
    private final TrustedProxyClientAddressResolver resolver = new TrustedProxyClientAddressResolver(List.of("10.0.0.0/8"));

    @Test
    void withTheSecretTheVisitorIsTheOneCloudflareNames() throws Exception {
        var request = request("/api/auth/login", SECRET, "2001:db8::7");
        var response = run(new EdgeFilter(SECRET, false), request);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeader("X-Edge-Verified")).isEqualTo("true");
        assertThat(resolver.resolve(request)).isEqualTo("2001:db8:0:0:0:0:0:7");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "synthetic-edge-secret-for-tests-0002", "synthetic-edge-secret"})
    void withoutTheRightSecretTheNamedVisitorIsIgnored(String sent) throws Exception {
        var request = request("/api/auth/login", sent, "203.0.113.50");
        var response = run(new EdgeFilter(SECRET, false), request);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeader("X-Edge-Verified")).isNull();
        assertThat(resolver.resolve(request)).isEqualTo("198.51.100.4");
    }

    @Test
    void withoutConfigurationNothingChanges() throws Exception {
        var request = request("/api/auth/login", "", "203.0.113.50");
        assertThat(run(new EdgeFilter("", false), request).getHeader("X-Edge-Verified")).isNull();
        assertThat(resolver.resolve(request)).isEqualTo("198.51.100.4");
    }

    @ParameterizedTest
    @ValueSource(strings = {"evil.example.com", "203.0.113.50, 1.1.1.1", ""})
    void anAddressThatIsNotOneAddressFallsBack(String address) throws Exception {
        var request = request("/api/auth/login", SECRET, address);
        run(new EdgeFilter(SECRET, false), request);
        assertThat(resolver.resolve(request)).isEqualTo("198.51.100.4");
    }

    @Test
    void whenRequiredADirectCallIsRefusedBeforeReachingTheApplication() throws Exception {
        var chain = new MockFilterChain();
        var response = new MockHttpServletResponse();
        new EdgeFilter(SECRET, true).doFilter(request("/api/auth/login", "", "203.0.113.50"), response, chain);

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString()).contains("ACCESO_DIRECTO_NO_PERMITIDO").doesNotContain(SECRET);
        assertThat(chain.getRequest()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/actuator/health/readiness"})
    void whenRequiredTheHealthCheckStillAnswersRailway(String path) throws Exception {
        assertThat(run(new EdgeFilter(SECRET, true), request(path, "", null)).getStatus()).isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/healthy", "/actuator/health/../info", "/actuator/info"})
    void whenRequiredNothingElseIsOpen(String path) throws Exception {
        assertThat(run(new EdgeFilter(SECRET, true), request(path, "", null)).getStatus()).isEqualTo(403);
    }

    @Test
    void aWrongConfigurationStopsTheStart() {
        assertThatThrownBy(() -> new EdgeFilter("", true)).hasMessageContaining("EDGE_SHARED_SECRET");
        assertThatThrownBy(() -> new EdgeFilter("corta", false)).hasMessageContaining("EDGE_SHARED_SECRET")
                .hasMessageNotContaining("corta");
    }

    private static MockHttpServletRequest request(String path, String secret, String visitor) {
        var request = new MockHttpServletRequest("POST", path);
        request.setRemoteAddr("10.1.2.3");
        request.addHeader("X-Forwarded-For", "198.51.100.4");
        if (!secret.isEmpty()) request.addHeader("X-OrdenFix-Edge", secret);
        if (visitor != null) request.addHeader("CF-Connecting-IP", visitor);
        return request;
    }

    private static MockHttpServletResponse run(EdgeFilter filter, MockHttpServletRequest request) throws Exception {
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
