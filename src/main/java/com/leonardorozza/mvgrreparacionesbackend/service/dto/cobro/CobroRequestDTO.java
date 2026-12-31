package com.leonardorozza.mvgrreparacionesbackend.service.dto.cobro;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.MetodoPago;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.UUID;

@Data
public class CobroRequestDTO {

    /** Optional for legacy clients; reuse this identity when retrying the same operation. */
    private UUID operacionId;

    @NotNull
    @Positive
    @Digits(integer = 8, fraction = 2)
    private BigDecimal monto;

    @NotNull
    private MetodoPago metodo;

    @Size(max = 120)
    @Texto
    private String referencia;

    @Size(max = 255)
    @Texto(renglones = true)
    private String observaciones;
}
