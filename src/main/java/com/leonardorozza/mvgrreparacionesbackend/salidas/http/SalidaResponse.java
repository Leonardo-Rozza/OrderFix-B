package com.leonardorozza.mvgrreparacionesbackend.salidas.http;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.MetodoPago;
import com.leonardorozza.mvgrreparacionesbackend.salidas.persistence.CategoriaSalida;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** @param puedeAnular whether the caller can void it right now */
public record SalidaResponse(
        Long id,
        LocalDate fecha,
        BigDecimal monto,
        MetodoPago metodo,
        CategoriaSalida categoria,
        String detalle,
        String registradaPor,
        LocalDateTime registradaAt,
        Estado estado,
        LocalDateTime anuladaAt,
        String anuladaPor,
        String motivoAnulacion,
        boolean puedeAnular
) {
    public enum Estado { ACTIVA, ANULADA }
}
