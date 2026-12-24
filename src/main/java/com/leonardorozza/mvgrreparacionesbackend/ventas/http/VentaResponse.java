package com.leonardorozza.mvgrreparacionesbackend.ventas.http;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.MetodoPago;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** @param puedeAnular whether the caller can void this sale right now */
public record VentaResponse(
        Long id,
        int numero,
        LocalDateTime fecha,
        BigDecimal total,
        MetodoPago metodo,
        String referencia,
        String vendedor,
        Estado estado,
        LocalDateTime anuladaAt,
        String anuladaPor,
        String motivoAnulacion,
        boolean stockDevuelto,
        boolean puedeAnular,
        List<Item> items
) {
    public enum Estado { ACTIVA, ANULADA }

    /** @param costo unit cost in pesos, only for an ADMIN; null when it is unknown */
    public record Item(Long articuloId, String nombre, int cantidad, BigDecimal precio, BigDecimal subtotal, BigDecimal costo) {
    }
}
