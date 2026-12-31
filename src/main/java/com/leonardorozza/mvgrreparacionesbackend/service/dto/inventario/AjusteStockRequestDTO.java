package com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.DistintoDeCero;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/**
 * Ajuste de stock: delta positivo (entrada/compra) o negativo (salida).
 */
@Data
public class AjusteStockRequestDTO {

    @NotNull
    @DistintoDeCero(message = "El ajuste no puede ser 0.")
    @Min(-ArticuloRequestDTO.STOCK_MAXIMO)
    @Max(ArticuloRequestDTO.STOCK_MAXIMO)
    private Integer delta;

    @Size(max = 255)
    @Texto(renglones = true)
    private String motivo;

    /** What each unit cost this time, in pesos. Only with stock that comes in, and honoured for ADMIN only. */
    @Positive
    @Digits(integer = 8, fraction = 2)
    private BigDecimal costo;

    /** The same in dollars; one or the other. */
    @Positive
    @Digits(integer = 4, fraction = 2)
    private BigDecimal costoUsd;

    /** Give the article the price suggested for the new cost. Without a cost or a markup it does nothing. */
    private boolean cambiarPrecio;
}
