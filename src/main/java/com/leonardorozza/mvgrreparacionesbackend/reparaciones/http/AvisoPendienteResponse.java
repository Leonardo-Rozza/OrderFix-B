package com.leonardorozza.mvgrreparacionesbackend.reparaciones.http;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.MotivoAviso;

import java.time.LocalDateTime;

/** One customer to notify. Nothing about money: every employee sees this list. */
public record AvisoPendienteResponse(
        Long reparacionId,
        String numeroOrden,
        String cliente,
        /** As the customer left it; null when there is no number WhatsApp could use. */
        String telefono,
        String equipo,
        EstadoReparacion estado,
        MotivoAviso motivo,
        /** Since when the order is in {@code estado}. */
        LocalDateTime desde,
        /** The last notice since then; null when nobody has told the customer. */
        LocalDateTime ultimoAviso
) {
}
