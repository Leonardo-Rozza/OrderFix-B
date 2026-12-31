package com.leonardorozza.mvgrreparacionesbackend.service.dto.taller;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record DatosCobroRequestDTO(
        @Size(max = 120)
        @Texto String alias,

        @Size(max = 160)
        @Texto String titular,

        @Size(max = 120)
        @Texto String entidad,

        @NotNull
        Boolean mostrarEnResumen,

        /** Optional: absent (null) keeps the current value. */
        Boolean empleadosVenCajaDelDia
) {
    public DatosCobroRequestDTO(String alias, String titular, String entidad, Boolean mostrarEnResumen) {
        this(alias, titular, entidad, mostrarEnResumen, null);
    }

    public DatosCobroRequestDTO {
        alias = normalizar(alias);
        titular = normalizar(titular);
        entidad = normalizar(entidad);
    }

    private static String normalizar(String valor) {
        if (valor == null) {
            return null;
        }
        String normalizado = valor.trim();
        return normalizado.isEmpty() ? null : normalizado;
    }
}
