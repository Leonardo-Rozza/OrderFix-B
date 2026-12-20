package com.leonardorozza.mvgrreparacionesbackend.auth.google;

/** What a verified Google access token proves: the stable identity, an email Google has verified, and when the token dies. */
public record GoogleIdentity(String sub, String email, String name, java.time.Instant expiresAt) {
    @Override public String toString() { return "GoogleIdentity[redacted]"; }
}
