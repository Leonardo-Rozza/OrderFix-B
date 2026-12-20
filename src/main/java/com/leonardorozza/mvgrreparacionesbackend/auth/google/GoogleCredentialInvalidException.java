package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.leonardorozza.mvgrreparacionesbackend.exceptions.UnauthorizedException;

/** The Google credential is not acceptable (401). Deliberately carries no detail: it may be an attacker's input. */
public class GoogleCredentialInvalidException extends UnauthorizedException {
    public static final String CODE = "GOOGLE_CREDENCIAL_INVALIDA";
    public static final String MESSAGE = "No pudimos verificar tu cuenta de Google. Probá de nuevo.";

    public GoogleCredentialInvalidException() {
        super(CODE, MESSAGE);
    }
}
