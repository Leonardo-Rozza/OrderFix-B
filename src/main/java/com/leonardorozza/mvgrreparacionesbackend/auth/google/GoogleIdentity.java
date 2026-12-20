package com.leonardorozza.mvgrreparacionesbackend.auth.google;

/** What a verified Google ID token proves: the stable identity and an email Google has verified. */
public record GoogleIdentity(String sub, String email, String name, java.time.Instant issuedAt) {
    @Override public String toString() { return "GoogleIdentity[redacted]"; }
}
