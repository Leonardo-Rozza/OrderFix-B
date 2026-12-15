package com.leonardorozza.mvgrreparacionesbackend.reparaciones.http;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.util.List;

/**
 * Body para cambiar el estado de una reparación: { "estado": "EN_PROCESO" }.
 * {@code precioFinal} es opcional: permite fijar el precio final en el mismo paso (p. ej. al entregar).
 * {@code repuestosSinDevolver} (optional, only for CANCELADO): ids of inventory parts whose stock must NOT
 * go back; null or empty returns everything.
 */
public record CambiarEstadoRequest(
        @NotNull EstadoReparacion estado,
        @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal precioFinal,
        List<@NotNull Long> repuestosSinDevolver
) {
}
