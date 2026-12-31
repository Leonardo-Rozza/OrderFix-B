package com.leonardorozza.mvgrreparacionesbackend.service.dto.presupuesto;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.CalidadRepuesto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoItemPresupuesto;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record ItemPresupuestoDTO(
        @NotBlank @Size(max = 255) @Texto String descripcion,
        @Min(1) @Max(value = 9999, message = "La cantidad máxima por ítem es 9999.") int cantidad,
        @NotNull @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal precioUnitario,
        /** MANO_DE_OBRA | REPUESTO | SIN_DESGLOSE, este último solo y con cantidad 1 (null = MANO_DE_OBRA). */
        TipoItemPresupuesto tipoItem,
        /** Solo repuestos: ORIGINAL | ALTERNATIVO | USADO_REACONDICIONADO (opcional). */
        CalidadRepuesto calidad
) {
}
