package com.leonardorozza.mvgrreparacionesbackend.service.dto.cobro;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.MetodoPago;
import com.leonardorozza.mvgrreparacionesbackend.salidas.http.SalidasResumen;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Resumen de caja de un período: total cobrado, cantidad de cobros, desglose por método.
 *
 * @param salidas lo que salió en el período; null para un empleado, porque incluye sueldos y retiros
 */
public record CajaResumenDTO(
        LocalDate desde,
        LocalDate hasta,
        BigDecimal totalCobrado,
        long cantidad,
        Map<MetodoPago, BigDecimal> porMetodo,
        List<CobroResponseDTO> cobros,
        SalidasResumen salidas
) {
}
