package com.leonardorozza.mvgrreparacionesbackend.config.filter;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TrustedProxyClientAddressResolverTest {

    private static final List<String> RAILWAY = List.of("10.0.0.0/8", "100.64.0.0/10", "fd00::/8");

    private static MockHttpServletRequest request(String peer, String... forwarded) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(peer);
        for (String value : forwarded) request.addHeader("X-Forwarded-For", value);
        return request;
    }

    @Test
    void spoofedLeftmostEntryIsIgnoredAndRightmostUntrustedWins() {
        var resolver = new TrustedProxyClientAddressResolver(RAILWAY);
        assertThat(resolver.resolve(request("10.1.2.3", "1.1.1.1, 203.0.113.9, 10.9.9.9")))
                .isEqualTo("203.0.113.9");
    }

    @Test
    void untrustedPeerIgnoresForwardedHeader() {
        var resolver = new TrustedProxyClientAddressResolver(RAILWAY);
        assertThat(resolver.resolve(request("198.51.100.7", "1.1.1.1"))).isEqualTo("198.51.100.7");
    }

    @Test
    void emptyConfigurationUsesSocketPeerOnly() {
        var resolver = new TrustedProxyClientAddressResolver(List.of());
        assertThat(resolver.resolve(request("10.1.2.3", "1.1.1.1"))).isEqualTo("10.1.2.3");
    }

    @Test
    void ipv6PeerAndClientAreSupported() {
        var resolver = new TrustedProxyClientAddressResolver(RAILWAY);
        assertThat(resolver.resolve(request("fd00::1", "2001:db8::5, fd00::2"))).isEqualTo("2001:db8:0:0:0:0:0:5");
        assertThat(resolver.resolve(request("2001:db8::99", "1.1.1.1"))).isEqualTo("2001:db8:0:0:0:0:0:99");
    }

    @Test
    void allTrustedOrMissingOrMalformedHeaderFallsBackToPeer() {
        var resolver = new TrustedProxyClientAddressResolver(RAILWAY);
        assertThat(resolver.resolve(request("10.1.2.3", "10.5.5.5, 100.64.0.1"))).isEqualTo("10.1.2.3");
        assertThat(resolver.resolve(request("10.1.2.3"))).isEqualTo("10.1.2.3");
        assertThat(resolver.resolve(request("10.1.2.3", "not-an-ip"))).isEqualTo("10.1.2.3");
        assertThat(resolver.resolve(request("10.1.2.3", "1.1.1.1, evil.example.com"))).isEqualTo("10.1.2.3");
        assertThat(resolver.resolve(request("10.1.2.3", "garbage, 10.5.5.5"))).isEqualTo("10.1.2.3");
    }

    @Test
    void oversizedHeaderOrTooManyHopsFallBackToPeer() {
        var resolver = new TrustedProxyClientAddressResolver(RAILWAY);
        assertThat(resolver.resolve(request("10.1.2.3", "1.1.1.1, ".repeat(40) + "2.2.2.2"))).isEqualTo("10.1.2.3");
        assertThat(resolver.resolve(request("10.1.2.3", "1".repeat(2000)))).isEqualTo("10.1.2.3");
    }

    @Test
    void multipleHeaderLinesAreTreatedAsOneChain() {
        var resolver = new TrustedProxyClientAddressResolver(RAILWAY);
        assertThat(resolver.resolve(request("10.1.2.3", "9.9.9.9", "203.0.113.4, 10.2.2.2"))).isEqualTo("203.0.113.4");
    }

    @Test
    void invalidCidrConfigurationFailsFast() {
        for (String bad : List.of("10.0.0.0", "10.0.0.0/33", "garbage/8", "10.0.0.0/x", "fd00::/129", "/8", "")) {
            assertThatThrownBy(() -> new TrustedProxyClientAddressResolver(List.of(bad)))
                    .as(bad).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void malformedTokenLeftOfAValidUntrustedHopDoesNotMoveTheClientToTheProxyBucket() {
        var resolver = new TrustedProxyClientAddressResolver(RAILWAY);
        assertThat(resolver.resolve(request("10.1.2.3", "evil.example.com, 203.0.113.9, 10.9.9.9")))
                .isEqualTo("203.0.113.9");
        assertThat(resolver.resolve(request("10.1.2.3", "1.1.1.1,,2.2.2.2"))).isEqualTo("2.2.2.2");
        assertThat(resolver.resolve(request("10.1.2.3", "x".repeat(65) + ", 203.0.113.9")))
                .isEqualTo("203.0.113.9");
    }

    @Test
    void walkStopsAtTheFirstMalformedTokenKeepingTheLastValidUntrustedHop() {
        var resolver = new TrustedProxyClientAddressResolver(RAILWAY);
        // 10.5.5.5 is trusted (skipped), then garbage: no valid untrusted hop seen, use the peer.
        assertThat(resolver.resolve(request("10.1.2.3", "1.1.1.1, garbage, 10.5.5.5"))).isEqualTo("10.1.2.3");
        // The spoofable leftmost entry is never reached once the walk stopped at the client.
        assertThat(resolver.resolve(request("10.1.2.3", "9.9.9.9, garbage, 203.0.113.9, 10.5.5.5")))
                .isEqualTo("203.0.113.9");
    }

    @Test
    void equivalentAddressSpellingsMapToOneCanonicalForm() {
        var resolver = new TrustedProxyClientAddressResolver(RAILWAY);
        String canonical = "2001:db8:0:0:0:0:0:5";
        assertThat(resolver.resolve(request("fd00::1", "2001:db8::5"))).isEqualTo(canonical);
        assertThat(resolver.resolve(request("fd00::1", "2001:0DB8:0:0:0:0:0:5"))).isEqualTo(canonical);
        assertThat(resolver.resolve(request("fd00::1", "2001:db8:0::5"))).isEqualTo(canonical);
        assertThat(resolver.resolve(request("2001:DB8::5"))).isEqualTo(canonical);
        assertThat(new TrustedProxyClientAddressResolver(List.of()).resolve(request("2001:0db8::0:5")))
                .isEqualTo(canonical);
        assertThat(resolver.resolve(request("198.51.100.7"))).isEqualTo("198.51.100.7");
        assertThat(resolver.resolve(request("::ffff:198.51.100.7"))).isEqualTo("198.51.100.7");
        assertThat(resolver.resolve(request("10.1.2.3", "::ffff:203.0.113.9"))).isEqualTo("203.0.113.9");
    }
}
