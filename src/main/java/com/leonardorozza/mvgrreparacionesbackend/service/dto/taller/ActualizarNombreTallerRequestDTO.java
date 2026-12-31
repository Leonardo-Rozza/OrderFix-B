package com.leonardorozza.mvgrreparacionesbackend.service.dto.taller;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * New name of the workshop, with the limit of the registration. It goes in one line of messages, receipts and the
 * tracking page, so pasted line breaks and control characters become a space.
 */
public record ActualizarNombreTallerRequestDTO(
        @NotBlank @Size(max = 120) String nombre
) {
    public ActualizarNombreTallerRequestDTO {
        nombre = nombre == null ? null : nombre.replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}\\s]+", " ").strip();
    }
}
