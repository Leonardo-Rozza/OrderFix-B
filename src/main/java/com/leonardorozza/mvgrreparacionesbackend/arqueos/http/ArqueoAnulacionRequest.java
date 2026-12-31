package com.leonardorozza.mvgrreparacionesbackend.arqueos.http;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ArqueoAnulacionRequest(@NotBlank @Size(max = 200) @Texto(renglones = true) String motivo) {
    public ArqueoAnulacionRequest {
        motivo = motivo == null ? null : motivo.strip();
    }
}
