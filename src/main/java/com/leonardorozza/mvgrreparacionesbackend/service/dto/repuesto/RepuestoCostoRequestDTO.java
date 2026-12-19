package com.leonardorozza.mvgrreparacionesbackend.service.dto.repuesto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

/** Body of {@code PATCH /api/repuestos/{id}/costo}. The cost is required here: clearing it goes through PUT. */
public record RepuestoCostoRequestDTO(
        @NotNull @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal costo) {
}
