package com.leonardorozza.mvgrreparacionesbackend.arqueos.http;

import com.leonardorozza.mvgrreparacionesbackend.arqueos.persistence.Arqueo;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * An INICIO compares nothing: desde, inicial, cobros, salidas, anulaciones, esperado and diferencia are null.
 *
 * @param puedeAnular whether the caller can void it right now
 */
public record ArqueoResponse(
        Long id,
        Arqueo.Tipo tipo,
        LocalDateTime desde,
        LocalDateTime hasta,
        BigDecimal inicial,
        BigDecimal cobros,
        BigDecimal salidas,
        BigDecimal anulaciones,
        BigDecimal esperado,
        BigDecimal contado,
        BigDecimal diferencia,
        BigDecimal dejado,
        String nota,
        String registradoPor,
        Estado estado,
        LocalDateTime anuladoAt,
        String anuladoPor,
        String motivoAnulacion,
        boolean puedeAnular
) {
    public enum Estado { ACTIVO, ANULADO }
}
