package com.leonardorozza.mvgrreparacionesbackend.service.dto.reparacion;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoReparacion;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;

import java.math.BigDecimal;

/**
 * Body para cambiar el estado de una reparación: { "estado": "EN_PROCESO" }.
 * {@code precioFinal} es opcional: permite fijar el precio final en el mismo paso (p. ej. al entregar).
 */
@Data
public class CambiarEstadoRequestDTO {

    @NotNull
    private EstadoReparacion estado;

    @PositiveOrZero
    @Digits(integer = 8, fraction = 2)
    private BigDecimal precioFinal;
}
