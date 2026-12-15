package com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoMovimientoStock;

import java.time.LocalDateTime;

public record MovimientoStockResponseDTO(
        Long id,
        TipoMovimientoStock tipo,
        int delta,
        int stockResultante,
        String motivo,
        Long reparacionId,
        String numeroOrden,
        String usuario,
        LocalDateTime fecha
) {
}
