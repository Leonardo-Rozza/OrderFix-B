package com.leonardorozza.mvgrreparacionesbackend.ventas.http;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.MetodoPago;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** @param operacionId identity of the ticket; send the same one when retrying */
public record VentaRequest(
        @NotNull UUID operacionId,
        @NotNull MetodoPago metodo,
        @Size(max = 120) @Texto String referencia,
        @NotEmpty @Size(max = 50, message = "Una venta admite hasta 50 productos distintos.") List<@Valid @NotNull Item> items
) {
    public VentaRequest {
        referencia = referencia == null || referencia.isBlank() ? null : referencia.strip();
    }

    /**
     * An article of the inventory ({@code articuloId}) or a loose item ({@code nombre}).
     * {@code precio} is what was charged for each unit, which may differ from the list price.
     */
    public record Item(
            Long articuloId,
            @Size(max = 120) @Texto String nombre,
            @NotNull @Min(1) @Max(1000) Integer cantidad,
            @NotNull @Positive @Digits(integer = 8, fraction = 2) BigDecimal precio
    ) {
        public Item {
            nombre = nombre == null || nombre.isBlank() ? null : nombre.strip();
        }

        @AssertTrue(message = "Escribí qué se vendió.")
        public boolean isIdentificado() {
            return articuloId != null || nombre != null;
        }
    }
}
