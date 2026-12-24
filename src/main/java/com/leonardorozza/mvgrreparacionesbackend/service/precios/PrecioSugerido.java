package com.leonardorozza.mvgrreparacionesbackend.service.precios;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Suggested sale price: cost in pesos plus the workshop's markup on cost, rounded up to the next 100 pesos.
 * Pure arithmetic with no state; every screen and list uses this one place.
 */
public final class PrecioSugerido {

    /** Largest amount the money columns (NUMERIC(10,2)) can hold. */
    static final BigDecimal MAXIMO = new BigDecimal("99999999.99");
    private static final BigDecimal CIEN = BigDecimal.valueOf(100);
    /** A price under 95 % of the suggestion is behind; the tolerance absorbs the daily rate moves. */
    private static final BigDecimal TOLERANCIA = new BigDecimal("0.95");

    private PrecioSugerido() {
    }

    /**
     * @return the suggestion, or null when there is none: no cost, a zero cost, no markup, or a result that does
     *         not fit the money columns (it is dropped, never capped: a wrong price is worse than none)
     */
    public static BigDecimal calcular(BigDecimal costoEnPesos, BigDecimal recargoPorcentaje) {
        if (costoEnPesos == null || recargoPorcentaje == null || costoEnPesos.signum() <= 0) {
            return null;
        }
        BigDecimal factor = BigDecimal.ONE.add(recargoPorcentaje.divide(CIEN));
        BigDecimal sugerido = costoEnPesos.multiply(factor).setScale(-2, RoundingMode.CEILING)
                .setScale(2, RoundingMode.UNNECESSARY);
        return sugerido.compareTo(MAXIMO) > 0 ? null : sugerido;
    }

    /**
     * Following the cost can only raise a price: a workshop that sells above its markup would lose that margin, and
     * with an answer remembered for every article nobody would see it happen.
     */
    public static boolean sube(BigDecimal precio, BigDecimal sugerido) {
        return sugerido != null && (precio == null || sugerido.compareTo(precio) > 0);
    }

    /** The sale price is under 95 % of the suggestion. No suggestion or no price means not behind. */
    public static boolean atrasado(BigDecimal precio, BigDecimal sugerido) {
        return precio != null && sugerido != null && precio.compareTo(sugerido.multiply(TOLERANCIA)) < 0;
    }
}
