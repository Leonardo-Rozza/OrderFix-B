package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

@Component
public class GoogleReauthenticator implements GoogleReauthentication {

    /** The ID token must have been issued this recently: it is a confirmation made now, not a stored session. */
    static final Duration MAX_AGE = Duration.ofMinutes(5);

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
            Instant issuedAt = identity.issuedAt();
            return user.getGoogleSub().equals(identity.sub()) && issuedAt != null
                    && !issuedAt.isBefore(clock.instant().minus(MAX_AGE));
        } catch (GoogleCredentialInvalidException invalid) {
            return false;
        }
    }
}
