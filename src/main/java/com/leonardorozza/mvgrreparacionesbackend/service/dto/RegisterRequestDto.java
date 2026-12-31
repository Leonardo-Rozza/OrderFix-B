package com.leonardorozza.mvgrreparacionesbackend.service.dto;

import com.leonardorozza.mvgrreparacionesbackend.shared.Textos;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.TelefonoValido;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.shared.EmailNormalizer;
import com.leonardorozza.mvgrreparacionesbackend.shared.PasswordBytes;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Alta de un taller nuevo (onboarding) junto con su usuario administrador.
 * {@code documentosAceptados} lists the legal documents the user accepted; it is only enforced
 * while documents are published.
 */
public record RegisterRequestDto(
        @NotBlank @Size(max = 120) @Texto String nombreTaller,
        @Size(max = 20) @TelefonoValido @Texto String telefonoTaller,
        @NotBlank @Size(max = 50) @Texto String nombreAdmin,
        @NotBlank @Email @Size(max = 254) @Texto String email,
        @NotBlank @Size(min = 6) @PasswordBytes String password,
        @Size(max = 10) List<@NotNull @Positive Long> documentosAceptados
) {
    public RegisterRequestDto {
        telefonoTaller = Textos.limpiarOpcional(telefonoTaller);
        email = EmailNormalizer.normalize(email);
        if (documentosAceptados == null) documentosAceptados = List.of();
    }

    public RegisterRequestDto(String nombreTaller, String telefonoTaller, String nombreAdmin, String email, String password) {
        this(nombreTaller, telefonoTaller, nombreAdmin, email, password, List.of());
    }
}
