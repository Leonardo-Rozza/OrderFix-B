package com.leonardorozza.mvgrreparacionesbackend.consent;

import com.leonardorozza.mvgrreparacionesbackend.config.filter.PublicEndpointRateLimitFilter;
import com.leonardorozza.mvgrreparacionesbackend.config.security.RateLimitProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/** Public document reads share the tracking-read limits but keep their own quota per client address. */
class ConsentRateLimitTest {
    private PublicEndpointRateLimitFilter filter;

    @BeforeEach
    void setUp() {
        RateLimitProperties properties = new RateLimitProperties();
        properties.setPublicTrackingRead(new RateLimitProperties.Limit(2, Duration.ofMinutes(1)));
        filter = new PublicEndpointRateLimitFilter(properties, Clock.fixed(Instant.parse("2026-12-11T10:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void thirdDocumentReadFromTheSameAddressIs429AcrossListAndDetail() throws Exception {
        assertThat(get("/api/legales/documentos", "10.0.0.1").getStatus()).isEqualTo(200);
        assertThat(get("/api/legales/documentos/5", "10.0.0.1").getStatus()).isEqualTo(200);
        var limited = get("/api/legales/documentos", "10.0.0.1");
        assertThat(limited.getStatus()).isEqualTo(429);
        assertThat(limited.getHeader("Retry-After")).isEqualTo("60");
        assertThat(get("/api/legales/documentos", "10.0.0.2").getStatus()).isEqualTo(200);
    }

    @Test
    void trackingAndPrivateConsentRoutesDoNotShareOrConsumeTheDocumentQuota() throws Exception {
        for (int i = 0; i < 5; i++) assertThat(get("/api/legales/pendientes", "10.0.0.3").getStatus()).isEqualTo(200);
        assertThat(get("/api/legales/documentos", "10.0.0.3").getStatus()).isEqualTo(200);
        assertThat(get("/api/legales/documentos", "10.0.0.3").getStatus()).isEqualTo(200);
        assertThat(get("/api/seguimiento/abc", "10.0.0.3").getStatus()).isEqualTo(200);
    }

    private MockHttpServletResponse get(String path, String address) throws Exception {
        var request = new MockHttpServletRequest("GET", path);
        request.setRemoteAddr(address);
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
