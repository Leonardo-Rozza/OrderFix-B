package com.leonardorozza.mvgrreparacionesbackend.salidas.http;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.MetodoPago;
import com.leonardorozza.mvgrreparacionesbackend.salidas.persistence.CategoriaSalida;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * @param operacionId identity of the form; send the same one when retrying
 * @param fecha       business day it belongs to; today when it is not sent
 */
public record SalidaRequest(
        @NotNull UUID operacionId,
        @NotNull @Positive @Digits(integer = 8, fraction = 2) BigDecimal monto,
        @NotNull MetodoPago metodo,
        @NotNull CategoriaSalida categoria,
        @Size(max = 200) @Texto String detalle,
        LocalDate fecha
) {
    public SalidaRequest {
        detalle = detalle == null || detalle.isBlank() ? null : detalle.strip();
    }

    @AssertTrue(message = "Escribí en qué se gastó.")
    public boolean isExplicada() {
        return categoria != CategoriaSalida.OTRO || detalle != null;
    }
}
