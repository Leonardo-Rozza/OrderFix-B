package com.leonardorozza.mvgrreparacionesbackend.service.dto;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;

import java.time.LocalDate;
import java.time.Instant;
import java.util.Map;

/**
 * Estado del plan del taller actual + consumo del mes (para mostrar en la UI).
 * limiteReparacionesMes es null cuando el plan no tiene tope (PRO).
 * ofertaPro es null si no puede presentarse un precio/moneda válido; no cambia capacidades.
 * funciones = mapa { funcion -> habilitada } para que el front muestre/oculte secciones PRO.
 * diasRestantesPrueba = días (fechas argentinas) de hoy a fechaFinTrial: 0 el último día; null fuera del trial.
 * soloLectura = el taller no tiene acceso PRO: inventario y cobros se pueden leer pero no modificar.
 * cortesiaProHasta = last day of an active PRO courtesy (null when none or expired); its reason is never exposed.
 */
public record SuscripcionResponseDto(
        PlanType plan,
        EstadoSuscripcion estado,
        LocalDate fechaInicio,
        LocalDate fechaFinTrial,
        LocalDate proximoCobro,
        long reparacionesEsteMes,
        Integer limiteReparacionesMes,
        Map<String, Boolean> funciones,
        OfertaProResponseDto ofertaPro,
        Instant accesoProHasta,
        boolean renovacionCancelada,
        Integer diasRestantesPrueba,
        boolean soloLectura,
        LocalDate cortesiaProHasta
) {
}
