package com.leonardorozza.mvgrreparacionesbackend.service.dto.presupuesto;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoPresupuesto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class PresupuestoRequestDTO {

    @NotEmpty
    @Size(max = 50, message = "Un presupuesto admite hasta 50 ítems.")
    @Valid
    private List<@NotNull(message = "El ítem no puede estar vacío.") ItemPresupuestoDTO> items;

    @Size(max = 1000)
    @Texto(renglones = true)
    private String observaciones;

    /** ORIGINAL | ADICIONAL (null = ORIGINAL). */
    private TipoPresupuesto tipo;

    /** Días de validez (null = default del backend, 7). */
    @Min(1)
    @Max(value = 365, message = "La validez máxima es de 365 días.")
    private Integer validezDias;
}
