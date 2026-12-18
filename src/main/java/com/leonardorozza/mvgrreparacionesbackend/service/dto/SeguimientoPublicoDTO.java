package com.leonardorozza.mvgrreparacionesbackend.service.dto;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.presupuesto.PresupuestoPublicoDTO;

import java.time.LocalDate;

/**
 * Vista pública (sin login) del estado de una reparación. Datos mínimos, sin info sensible.
 * Incluye el último presupuesto (si hay) para que el cliente pueda aprobarlo/rechazarlo y el teléfono
 * del taller (puede ser null) para que pueda contactarlo. {@code finalizada} es siempre false aquí.
 */
public record SeguimientoPublicoDTO(
        String codigo,
        EstadoReparacion estado,
        String marca,
        String modelo,
        String taller,
        String tallerTelefono,
        LocalDate fechaIngreso,
        LocalDate fechaEstimadaEntrega,
        boolean finalizada,
        PresupuestoPublicoDTO presupuesto
) implements SeguimientoRespuesta {
}
