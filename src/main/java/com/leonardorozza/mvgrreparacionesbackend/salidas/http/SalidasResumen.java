package com.leonardorozza.mvgrreparacionesbackend.salidas.http;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.MetodoPago;
import com.leonardorozza.mvgrreparacionesbackend.salidas.persistence.CategoriaSalida;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/** What went out in a period, without the voided ones. Every method and category is present, with zero if unused. */
public record SalidasResumen(
        LocalDate desde,
        LocalDate hasta,
        BigDecimal total,
        long cantidad,
        Map<MetodoPago, BigDecimal> porMetodo,
        Map<CategoriaSalida, BigDecimal> porCategoria
) {
}
