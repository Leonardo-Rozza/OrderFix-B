package com.leonardorozza.mvgrreparacionesbackend.config.security;

import com.leonardorozza.mvgrreparacionesbackend.config.filter.TrustedProxyClientAddressResolver;
import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "security.rate-limit")
public class RateLimitProperties {

    private static final Logger LOG = LoggerFactory.getLogger(RateLimitProperties.class);
    private static final int MAX_REQUESTS_PER_WINDOW = 10_000;
    private static final Duration MAX_WINDOW = Duration.ofDays(1);

    private boolean enabled = true;
    /**
     * @deprecated No longer trusts any forwarded hop; use {@link #trustedProxyCidrs}.
     * Kept only so a leftover TRUST_FORWARDED_HEADERS=true is detected and warned about.
     */
    @Deprecated
    private boolean trustForwardedHeaders = false;
    /** CIDRs of reverse proxies allowed to supply X-Forwarded-For. Empty = socket peer only. */
    private List<String> trustedProxyCidrs = new ArrayList<>();
    private Limit login = new Limit(10, Duration.ofMinutes(1));
    private Limit register = new Limit(5, Duration.ofHours(1));
    private Limit accountRecovery = new Limit(5, Duration.ofMinutes(15));
    private Limit publicTrackingRead = new Limit(60, Duration.ofMinutes(1));
    private Limit publicTrackingAction = new Limit(10, Duration.ofMinutes(10));
    private Limit publicLegalRequirements = new Limit(60, Duration.ofMinutes(1));
    private Limit publicLegalDocuments = new Limit(60, Duration.ofMinutes(1));
    private Limit mercadoPagoWebhook = new Limit(300, Duration.ofMinutes(1));

    @PostConstruct
    void validate() {
        if (trustForwardedHeaders) {
            LOG.warn("TRUST_FORWARDED_HEADERS ya no tiene efecto (confiar en el primer salto de "
                    + "X-Forwarded-For es falsificable). Configurá TRUSTED_PROXY_CIDRS con los CIDR del proxy.");
        }
        // Fails startup on any invalid CIDR.
        new TrustedProxyClientAddressResolver(trustedProxyCidrs);
        validate("login", login);
        validate("register", register);
        validate("account-recovery", accountRecovery);
        validate("public-tracking-read", publicTrackingRead);
        validate("public-tracking-action", publicTrackingAction);
        validate("public-legal-documents", publicLegalDocuments);
        validate("public-legal-requirements", publicLegalRequirements);
        validate("mercado-pago-webhook", mercadoPagoWebhook);
    }

    private void validate(String name, Limit limit) {
        if (limit == null || limit.requests < 1 || limit.requests > MAX_REQUESTS_PER_WINDOW
                || limit.window == null || limit.window.isNegative()
                || limit.window.compareTo(MAX_WINDOW) > 0 || limit.window.toMillis() < 1) {
            throw new IllegalStateException("Rate limit inválido para " + name + '.');
        }
    }

    @Getter
    @Setter
    public static class Limit {
        private int requests;
        private Duration window;

        public Limit() {
        }

        public Limit(int requests, Duration window) {
            this.requests = requests;
            this.window = window;
        }
    }
}
