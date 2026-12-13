package com.leonardorozza.mvgrreparacionesbackend.reparaciones.http;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.MomentoFoto;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Foto del equipo. {@code momento} es opcional al enviar (default INGRESO).
 */
public record FotoRequest(
        @NotBlank @Size(max = 500) String url,
        MomentoFoto momento
) {
}
