package com.leonardorozza.mvgrreparacionesbackend.arqueos.http;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * The cash since the last count. Without an INICIO everything but {@code iniciado} is null.
 *
 * @param anulaciones       cash that moved because something from before {@code desde} was voided; negative when it went out
 * @param salidasAnteriores registered after {@code desde} with a date before that day: not subtracted from esperado
 * @param diferenciaAcumulada adding the closings since the last INICIO; negative when cash is missing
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
        BigDecimal salidasAnteriores,
        BigDecimal diferenciaAcumulada
) {
    public static CajaActual sinIniciar() {
        return new CajaActual(false, null, null, null, null, null, null, null, null, null);
    }
}
