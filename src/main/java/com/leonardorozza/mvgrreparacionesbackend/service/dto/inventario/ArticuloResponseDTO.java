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
        boolean enUso
) {
}
