package com.leonardorozza.mvgrreparacionesbackend.service.dto.precios;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Pricing settings of the workshop. {@code dolar} is the rate in use and {@code dolarOficial} the last published
 * one (both null when the table has no day yet and no own rate is set).
 */
public record PreciosConfigResponseDTO(
        Dolar dolar,
        DolarOficial dolarOficial,
        BigDecimal dolarPropio,
        BigDecimal recargo
) {

    /** @param origen OFICIAL or PROPIO; {@code fecha} is the published day, or the day the own rate was set */
    public record Dolar(BigDecimal valor, String origen, LocalDate fecha, boolean desactualizado) {
    }

    public record DolarOficial(BigDecimal valor, LocalDate fecha) {
    }
}
