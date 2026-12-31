package com.leonardorozza.mvgrreparacionesbackend.service.dto.cobro;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CobroAnulacionRequestDTO(
        @NotBlank
        @Size(max = 255)
        @Texto(renglones = true) String motivo
) {
    public CobroAnulacionRequestDTO {
        motivo = motivo == null ? null : motivo.trim();
    }
}
