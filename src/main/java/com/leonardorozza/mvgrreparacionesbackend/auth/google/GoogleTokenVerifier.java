package com.leonardorozza.mvgrreparacionesbackend.auth.google;

/** Port to the verification of a Google ID token, so tests never reach the network. */
public interface GoogleTokenVerifier {
    /** @throws GoogleCredentialInvalidException for any token that is not acceptable, whatever the reason */
    GoogleIdentity verify(String credential);
}
