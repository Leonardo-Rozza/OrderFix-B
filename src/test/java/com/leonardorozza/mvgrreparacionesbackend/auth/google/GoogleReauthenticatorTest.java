package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class GoogleReauthenticatorTest {
    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");
    private final GoogleAuthProperties properties = new GoogleAuthProperties();
    private Instant expiresAt = NOW.plusSeconds(3569);
    private final GoogleTokenVerifier verifier = credential -> {
        if (!credential.equals("good")) throw new GoogleCredentialInvalidException();
        return new GoogleIdentity("sub-1", "a@x.test", "A", expiresAt);
    };
    private final GoogleReauthenticator reauthenticator = new GoogleReauthenticator(properties, verifier, Clock.fixed(NOW, ZoneOffset.UTC));

    GoogleReauthenticatorTest() { properties.setEnabled(true); }

    private static User linked(String sub) {
        return User.builder().email("a@x.test").googleSub(sub).build();
    }

    @Test void confirmsAFreshCredentialOfTheLinkedGoogleAccount() {
        assertThat(reauthenticator.confirms(linked("sub-1"), "good")).isTrue();
    }

    @Test void rejectsACredentialOfAnotherGoogleAccount() {
        assertThat(reauthenticator.confirms(linked("sub-2"), "good")).isFalse();
    }

    @Test void rejectsAUserWithoutALinkedGoogleAccount() {
        assertThat(reauthenticator.confirms(linked(null), "good")).isFalse();
    }

    @Test void rejectsAnInvalidOrBlankCredential() {
        assertThat(reauthenticator.confirms(linked("sub-1"), "bad")).isFalse();
        assertThat(reauthenticator.confirms(linked("sub-1"), " ")).isFalse();
        assertThat(reauthenticator.confirms(linked("sub-1"), null)).isFalse();
    }

    @Test void rejectsATokenWithLessThan3300SecondsLeftSoItIsAFreshConfirmation() {
        expiresAt = NOW.plusSeconds(3299);
        assertThat(reauthenticator.confirms(linked("sub-1"), "good")).isFalse();
    }

    @Test void confirmsATokenWithExactly3300SecondsLeft() {
        expiresAt = NOW.plusSeconds(3300);
        assertThat(reauthenticator.confirms(linked("sub-1"), "good")).isTrue();
    }

    @Test void letsAnUnavailableGoogleThroughInsteadOfCallingItAWrongCredential() {
        GoogleReauthenticator down = new GoogleReauthenticator(properties,
                token -> { throw new GoogleUnavailableException(); }, Clock.fixed(NOW, ZoneOffset.UTC));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> down.confirms(linked("sub-1"), "good"))
                .isInstanceOf(GoogleUnavailableException.class);
    }

    @Test void rejectsEverythingWhileGoogleSignInIsDisabled() {
        properties.setEnabled(false);
        assertThat(reauthenticator.confirms(linked("sub-1"), "good")).isFalse();
    }
}
