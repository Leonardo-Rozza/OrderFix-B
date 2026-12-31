package com.leonardorozza.mvgrreparacionesbackend.service.dto.taller;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.TelefonoValido;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * New public contact phone of the workshop. Required: the tracking page builds its WhatsApp and
 * call links from it, so a blank value would only break them.
 */
public record ActualizarTelefonoTallerRequestDTO(
        @NotBlank @Size(max = 20) @TelefonoValido @Texto String telefono
) {
    public ActualizarTelefonoTallerRequestDTO {
        telefono = telefono == null ? null : telefono.trim();
    }
}
