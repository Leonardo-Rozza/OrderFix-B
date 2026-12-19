package com.leonardorozza.mvgrreparacionesbackend.service.finanzas;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Compares a month with the previous one expressed in this month's money. */
public final class ComparacionInflacion {

    private static final BigDecimal CIEN = BigDecimal.valueOf(100);

    private ComparacionInflacion() { }

    /**
     * @param anteriorAjustado previous figure times (1 + inflation / 100), 2 decimals
     * @param variacionReal    percentage change against it, 1 decimal; {@code null} when the adjusted figure is not
     *                         positive (a percentage over zero or a loss says nothing)
     */
    public record Cifra(BigDecimal anteriorAjustado, BigDecimal variacionReal) { }

    public static Cifra comparar(BigDecimal actual, BigDecimal anterior, BigDecimal inflacionPorcentaje) {
        BigDecimal ajustadoExacto = anterior.multiply(BigDecimal.ONE.add(inflacionPorcentaje.divide(CIEN)));
        BigDecimal variacion = null;
        if (ajustadoExacto.signum() > 0) {
            // From the unrounded figure: rounding first would shift the percentage.
            variacion = actual.subtract(ajustadoExacto).multiply(CIEN)
                    .divide(ajustadoExacto, 1, RoundingMode.HALF_UP);
        }
        return new Cifra(ajustadoExacto.setScale(2, RoundingMode.HALF_UP), variacion);
    }
}
