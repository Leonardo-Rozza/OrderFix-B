package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Sign in with Google. The client ID is public by design (it is also in the frontend); no client secret
 * is used: the access token is checked with Google's tokeninfo and userinfo endpoints. Disabled, the endpoint
 * answers 404. The endpoint URLs and timeouts are properties only so tests can point at a local stub.
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "google.auth")
public class GoogleAuthProperties {

    private boolean enabled = false;
    private String clientId;
    private String tokeninfoUrl = "https://oauth2.googleapis.com/tokeninfo";
    private String userinfoUrl = "https://openidconnect.googleapis.com/v1/userinfo";
    private Duration connectTimeout = Duration.ofSeconds(3);
    private Duration readTimeout = Duration.ofSeconds(5);

    @PostConstruct
    void validate() {
        if (enabled && (clientId == null || clientId.isBlank())) {
            throw new IllegalStateException("google.auth.client-id es obligatorio cuando google.auth.enabled=true.");
        }
    }
}
