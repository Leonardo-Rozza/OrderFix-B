package com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.shared.Textos;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Puts several articles in one category; null takes them out of the one they had. */
public record AsignarCategoriaRequest(
        @NotEmpty @Size(max = 500) List<@NotNull Long> articuloIds,
        @Size(max = 40) @Texto String categoria) {

    public AsignarCategoriaRequest {
        categoria = Textos.limpiarEspacios(categoria);
    }

    public record Resultado(int actualizados, String categoria) {
    }
}
