package com.leonardorozza.mvgrreparacionesbackend.reparaciones.http;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.CanalAviso;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;

import java.time.LocalDateTime;

/** A notice already recorded. {@code usuario} is null when the system wrote it (EMAIL). */
public record AvisoResponse(
        Long id,
        EstadoReparacion estado,
        CanalAviso canal,
        LocalDateTime fecha,
        String usuario
) {
}
