package com.leonardorozza.mvgrreparacionesbackend.service.dto.taller;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * New name of the workshop, with the limit of the registration. It goes in one line of messages, receipts and the
 * tracking page.
 */
public record ActualizarNombreTallerRequestDTO(
        @NotBlank @Size(max = 120) @Texto String nombre
) {
}
