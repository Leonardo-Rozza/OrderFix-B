package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GoogleAuthPropertiesTest {
    private static GoogleAuthProperties properties(boolean enabled, String clientId) {
        GoogleAuthProperties properties = new GoogleAuthProperties();
        properties.setEnabled(enabled);
        properties.setClientId(clientId);
        return properties;
    }

    @Test
    void enabledWithAClientIdIsValid() {
        properties(true, "abc.apps.googleusercontent.com").validate();
    }

    @Test
    void enabledWithoutAClientIdFailsFast() {
        assertThatThrownBy(() -> properties(true, " ").validate()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> properties(true, null).validate()).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void disabledNeedsNoClientId() {
        properties(false, "").validate();
    }

    @Test
    void isOffUntilConfigured() {
        assertThat(new GoogleAuthProperties().isEnabled()).isFalse();
    }
}
