package com.leonardorozza.mvgrreparacionesbackend.reparaciones.http;

/**
 * Resultado de una carga rápida. Devuelve los IDs creados para que el frontend
 * pueda navegar a completar los datos de cliente/equipo si hace falta.
 * {@code clienteNuevo} indica si se creó un cliente o se reutilizó uno existente
 * (match por teléfono dentro del taller).
 */
public record IngresoRapidoResponse(
        Long clienteId,
        Long equipoId,
        boolean clienteNuevo,
        ReparacionResponse reparacion
) {
}
