package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Sign in with Google. The client ID is public by design (it is also in the frontend); no client secret
 * is used because the ID token is verified against Google's public keys. Disabled, the endpoint answers 404.
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "google.auth")
public class GoogleAuthProperties {

    private boolean enabled = false;
    private String clientId;

    @PostConstruct
    void validate() {
        if (enabled && (clientId == null || clientId.isBlank())) {
            throw new IllegalStateException("google.auth.client-id es obligatorio cuando google.auth.enabled=true.");
        }
    }
}
