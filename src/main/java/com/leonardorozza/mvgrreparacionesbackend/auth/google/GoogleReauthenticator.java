package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

@Component
public class GoogleReauthenticator implements GoogleReauthentication {

    /** Google access tokens last 3599 s; one with at least this much life left was issued within about 5 minutes. */
    static final Duration MIN_REMAINING = Duration.ofSeconds(3300);

    private final GoogleAuthProperties properties;
    private final GoogleTokenVerifier verifier;
    private final Clock clock;

    public GoogleReauthenticator(GoogleAuthProperties properties, GoogleTokenVerifier verifier, Clock clock) {
        this.properties = properties;
        this.verifier = verifier;
        this.clock = clock;
    }

    @Override
    public boolean confirms(User user, String credencialGoogle) {
        if (!properties.isEnabled() || user == null || user.getGoogleSub() == null
                || credencialGoogle == null || credencialGoogle.isBlank()) {
            return false;
        }
        try {
            GoogleIdentity identity = verifier.verify(credencialGoogle);
            Instant expiresAt = identity.expiresAt();
            return user.getGoogleSub().equals(identity.sub()) && expiresAt != null
                    && !expiresAt.isBefore(clock.instant().plus(MIN_REMAINING));
        } catch (GoogleCredentialInvalidException invalid) {
            return false;
        }
    }
}
