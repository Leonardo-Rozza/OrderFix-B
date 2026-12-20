package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;

/** Confirms a sensitive action with Google instead of a password, for accounts that signed up with Google. */
public interface GoogleReauthentication {

    /** Never confirms anything; for contexts where Google sign-in does not exist. */
    GoogleReauthentication NONE = (user, credential) -> false;

    /**
     * True only for a fresh Google ID token whose identity is the one linked to {@code user}. Never throws for a
     * bad credential: a rejection is just {@code false}.
     */
    boolean confirms(User user, String credencialGoogle);
}
