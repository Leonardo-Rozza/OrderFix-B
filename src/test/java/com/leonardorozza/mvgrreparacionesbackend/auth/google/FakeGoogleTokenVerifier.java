package com.leonardorozza.mvgrreparacionesbackend.auth.google;

/** Test double: the access token is "sub|email|name" (name optional); anything else is rejected. No network. */
public class FakeGoogleTokenVerifier implements GoogleTokenVerifier {
    public static String credential(String sub, String email, String name) {
        return sub + "|" + email + "|" + (name == null ? "" : name);
    }

    @Override
    public GoogleIdentity verify(String credential) {
        if (credential == null) throw new GoogleCredentialInvalidException();
        String[] parts = credential.split("\\|", -1);
        if (parts.length != 3 || parts[0].isBlank() || parts[1].isBlank()) throw new GoogleCredentialInvalidException();
        return new GoogleIdentity(parts[0], parts[1].toLowerCase(), parts[2].isBlank() ? null : parts[2], java.time.Instant.now().plusSeconds(3590));
    }
}
