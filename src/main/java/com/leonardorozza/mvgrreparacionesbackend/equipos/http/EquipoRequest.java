package com.leonardorozza.mvgrreparacionesbackend.equipos.http;

import com.leonardorozza.mvgrreparacionesbackend.equipos.EquipoTipo;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record EquipoRequest(
        @NotBlank @Size(max = 60) String marca,
        @NotBlank @Size(max = 60) String modelo,
        /** Optional for older clients: create defaults to OTRO; update preserves the current type. */
        EquipoTipo tipo,
        @Size(max = 30) String imei,
        @Size(max = 40) String color,
        @Size(max = 255) String descripcion,
        @NotNull Long clienteId
) {
}
