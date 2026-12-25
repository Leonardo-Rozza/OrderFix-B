package com.leonardorozza.mvgrreparacionesbackend.arqueos.http;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * The cash since the last count. Without an INICIO everything but {@code iniciado} is null. For an employee the five
 * amounts after {@code inicial} are null.
 *
 * @param anulaciones       cash that moved because something from before {@code desde} was voided; negative when it went out
 * @param salidasAnteriores registered after {@code desde} with a date before that day: not subtracted from esperado
 */
public record CajaActual(
        boolean iniciado,
        LocalDateTime desde,
        String contadoPor,
        BigDecimal inicial,
        BigDecimal cobros,
        BigDecimal salidas,
        BigDecimal anulaciones,
        BigDecimal esperado,
        BigDecimal salidasAnteriores
) {
    public static CajaActual sinIniciar() {
        return new CajaActual(false, null, null, null, null, null, null, null, null);
    }
}
