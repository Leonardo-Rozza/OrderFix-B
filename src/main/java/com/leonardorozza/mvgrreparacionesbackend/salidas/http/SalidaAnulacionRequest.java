package com.leonardorozza.mvgrreparacionesbackend.salidas.http;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SalidaAnulacionRequest(@NotBlank @Size(max = 200) String motivo) {
    public SalidaAnulacionRequest {
        motivo = motivo == null ? null : motivo.strip();
    }
}
