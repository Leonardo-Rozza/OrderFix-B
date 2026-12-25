package com.leonardorozza.mvgrreparacionesbackend.service.dto;

import java.math.BigDecimal;

/**
 * La suscripción que Mercado Pago tiene vigente para el taller: lo que paga de verdad, no la oferta de hoy.
 *
 * @param precioDespues importe mensual cuando terminen los meses promocionales; null si no hay cambio previsto
 * @param cobrosPromocionRestantes cobros que faltan al precio actual; null si no hay cambio previsto
 */
public record RenovacionProResponseDto(
        Estado estado,
        BigDecimal precioMensual,
        String moneda,
        BigDecimal precioDespues,
        Integer cobrosPromocionRestantes
) {
    public enum Estado { ACTIVA, PAUSADA }
}
