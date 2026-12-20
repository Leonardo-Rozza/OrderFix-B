package com.leonardorozza.mvgrreparacionesbackend.auth.google;

/** Google did not answer (unreachable, timeout or 5xx): says nothing about the credential (503). */
public class GoogleUnavailableException extends RuntimeException {
    public static final String CODE = "GOOGLE_NO_RESPONDE";
    public static final String MESSAGE = "Google no respondió. Probá de nuevo en un momento.";

    public GoogleUnavailableException() {
        super(MESSAGE);
    }

    public String getCode() {
        return CODE;
    }
}
