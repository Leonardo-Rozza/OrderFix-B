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
 * accesoProHasta = the paid date, without the renewal margin.
 * cobroRechazado = the latest charge was rejected and the renewal is not cancelled.
 * margenHasta = end of the 3-day margin while PRO comes from payment, the renewal is not cancelled, and either
 * the charge was rejected or the paid date passed; otherwise null.
 * renovacion = the live Mercado Pago subscription and what it charges; null when there is none or it was cancelled.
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
        LocalDate cortesiaProHasta,
        boolean cobroRechazado,
        Instant margenHasta,
        RenovacionProResponseDto renovacion
) {
}
