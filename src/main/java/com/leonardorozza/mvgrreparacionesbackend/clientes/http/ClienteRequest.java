package com.leonardorozza.mvgrreparacionesbackend.clientes.http;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.TelefonoValido;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ClienteRequest(
        @NotBlank @Size(max = 60) String nombre,
        @NotBlank @Size(max = 60) String apellido,
        @NotBlank @Size(max = 20) @TelefonoValido(groups = TelefonoValido.Estricto.class) String telefono,
        @Email @Size(max = 120) String email,
        @Size(max = 255) String direccion
) {
}
