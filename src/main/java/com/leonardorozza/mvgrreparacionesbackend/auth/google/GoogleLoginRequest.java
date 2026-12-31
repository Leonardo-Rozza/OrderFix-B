package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.leonardorozza.mvgrreparacionesbackend.shared.Textos;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.TelefonoValido;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.shared.EmailNormalizer;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Google OAuth access token ({@code accessToken}) and, only when the person is new and already chose to sign up, the
 * same onboarding data as the regular registration. {@code nombreAdmin} defaults to the name Google gave.
 */
public record GoogleLoginRequest(
        @NotBlank @Size(max = 4096) String accessToken,
        @Size(max = 120) @Texto String nombreTaller,
        @Size(max = 50) @Texto String nombreAdmin,
        @Size(max = 20) @TelefonoValido @Texto String telefonoTaller,
        @Size(max = 10) List<@NotNull @Positive Long> documentosAceptados
) {
    public GoogleLoginRequest {
        if (nombreTaller != null && nombreTaller.isBlank()) nombreTaller = null;
        telefonoTaller = Textos.limpiarOpcional(telefonoTaller);
        if (documentosAceptados == null) documentosAceptados = List.of();
    }

    boolean quiereRegistrarse() {
        return nombreTaller != null;
    }

    @Override public String toString() { return "GoogleLoginRequest[redacted]"; }
}
