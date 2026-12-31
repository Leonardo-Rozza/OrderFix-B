package com.leonardorozza.mvgrreparacionesbackend.salidas.http;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SalidaAnulacionRequest(@NotBlank @Size(max = 200) @Texto(renglones = true) String motivo) {
    public SalidaAnulacionRequest {
        motivo = motivo == null ? null : motivo.strip();
    }
}
