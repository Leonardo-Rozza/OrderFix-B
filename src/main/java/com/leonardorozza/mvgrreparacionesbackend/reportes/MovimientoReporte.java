package com.leonardorozza.mvgrreparacionesbackend.reportes;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoMovimientoStock;

import java.time.LocalDateTime;

/** One change of stock, as the report reads it. */
public record MovimientoReporte(Long articuloId, TipoMovimientoStock tipo, int delta, int stockResultante,
                                LocalDateTime fecha) {
}
