package com.leonardorozza.mvgrreparacionesbackend.clientes.http;

import java.time.LocalDateTime;

public record ClienteResponse(
        Long id,
        String nombre,
        String apellido,
        String telefono,
        String email,
        String direccion,
        // Denormalizado (agregados); solo la lista los completa.
        long equiposCount,
        long reparacionesCount,
        LocalDateTime ultimaVisita
) {
}
