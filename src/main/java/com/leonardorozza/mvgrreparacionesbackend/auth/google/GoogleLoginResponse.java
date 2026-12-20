package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.AuthResponseDto;

/** {@code estado} is SESION (token, type, email, emailVerificado) or REGISTRO_PENDIENTE (email, nombreSugerido). */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record GoogleLoginResponse(String estado, String token, String type, String email,
                                  Boolean emailVerificado, String nombreSugerido) {
    public static final String SESION = "SESION";
    public static final String REGISTRO_PENDIENTE = "REGISTRO_PENDIENTE";

    public static GoogleLoginResponse sesion(AuthResponseDto session) {
        return new GoogleLoginResponse(SESION, session.token(), session.type(), session.email(),
                session.emailVerificado(), null);
    }

    public static GoogleLoginResponse registroPendiente(String email, String nombreSugerido) {
        return new GoogleLoginResponse(REGISTRO_PENDIENTE, null, null, email, null, nombreSugerido);
    }

    @Override public String toString() { return "GoogleLoginResponse[redacted]"; }
}
