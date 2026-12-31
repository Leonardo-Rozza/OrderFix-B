package com.leonardorozza.mvgrreparacionesbackend.clientes.http;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.TelefonoValido;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ClienteRequest(
        @NotBlank @Size(max = 60) @Texto String nombre,
        @NotBlank @Size(max = 60) @Texto String apellido,
        @NotBlank @Size(max = 20) @TelefonoValido(groups = TelefonoValido.Estricto.class) @Texto String telefono,
        @Email @Size(max = 120) @Texto String email,
        @Size(max = 255) @Texto String direccion
) {
}
