package com.leonardorozza.mvgrreparacionesbackend.auth.google;

/** Port to the verification of a Google OAuth access token, so tests never reach the network. */
public interface GoogleTokenVerifier {
    /**
     * @throws GoogleCredentialInvalidException for any token that is not acceptable, whatever the reason
     * @throws GoogleUnavailableException       when Google did not answer, so nothing is known about the token
     */
    GoogleIdentity verify(String accessToken);
}
