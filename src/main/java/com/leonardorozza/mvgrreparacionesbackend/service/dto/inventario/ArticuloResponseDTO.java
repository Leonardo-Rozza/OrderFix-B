package com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario;

import java.math.BigDecimal;

public record ArticuloResponseDTO(
        Long id,
        String nombre,
        String descripcion,
        String sku,
        BigDecimal precio,
        /** Unit cost; null for non-ADMIN callers and when unknown. */
        BigDecimal costo,
        int stock,
        int stockMinimo,
        boolean activo,
        boolean stockBajo,
        /** true when at least one repuesto references the article (it cannot be deleted). */
        boolean enUso,
        /** Unit cost in dollars; null for non-ADMIN callers and when the article is priced in pesos. */
        BigDecimal costoUsd,
        /** Price worth charging (cost + markup, rounded up to the next 100); null for non-ADMIN callers or without one. */
        BigDecimal precioSugerido,
        /** The sale price is under 95 % of the suggested one; always false for non-ADMIN callers. */
        boolean precioAtrasado,
        /** null when the article has none. */
        String categoria
) {
}
