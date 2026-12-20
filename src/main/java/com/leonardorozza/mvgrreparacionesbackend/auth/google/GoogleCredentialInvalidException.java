package com.leonardorozza.mvgrreparacionesbackend.auth.google;

/** The Google credential is not acceptable. Deliberately carries no detail: it may be an attacker's input. */
public class GoogleCredentialInvalidException extends RuntimeException {
    public static final String CODE = "GOOGLE_CREDENCIAL_INVALIDA";
    public static final String MESSAGE = "No pudimos verificar tu cuenta de Google. Probá de nuevo.";

    public GoogleCredentialInvalidException() {
        super(MESSAGE, null, false, false);
    }
}
