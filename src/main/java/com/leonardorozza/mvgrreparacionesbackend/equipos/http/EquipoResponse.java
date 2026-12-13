package com.leonardorozza.mvgrreparacionesbackend.equipos.http;

import com.leonardorozza.mvgrreparacionesbackend.equipos.EquipoTipo;

public record EquipoResponse(
        Long id,
        String marca,
        String modelo,
        EquipoTipo tipo,
        String imei,
        String color,
        String descripcion,
        Long clienteId,
        // Denormalizado
        String clienteNombre,
        String clienteApellido,
        String clienteTelefono,
        long reparacionesCount
) {
}
