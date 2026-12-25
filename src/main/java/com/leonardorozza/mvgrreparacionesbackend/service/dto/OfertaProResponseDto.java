package com.leonardorozza.mvgrreparacionesbackend.service.dto;

import java.math.BigDecimal;

/**
 * Oferta mensual vigente de PRO, sin configuración privada del proveedor.
 * La disponibilidad operativa no concede permisos ni garantiza elegibilidad:
 * el checkout conserva sus validaciones de rol, estado e idempotencia.
 * Con promoción, precioMensual rige los próximos mesesPromocion cobros y después se paga precioDespues;
 * sin promoción ambos son null.
 */
public record OfertaProResponseDto(
        BigDecimal precioMensual,
        String moneda,
        boolean contratacionDisponible,
        BigDecimal precioDespues,
        Integer mesesPromocion
) {}
