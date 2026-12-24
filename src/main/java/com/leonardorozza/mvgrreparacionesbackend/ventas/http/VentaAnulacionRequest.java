package com.leonardorozza.mvgrreparacionesbackend.ventas.http;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** @param devolverStock whether the products came back to the inventory; true when it is not sent */
public record VentaAnulacionRequest(@NotBlank @Size(max = 200) String motivo, Boolean devolverStock) {
    public VentaAnulacionRequest {
        motivo = motivo == null ? null : motivo.strip();
        devolverStock = devolverStock == null || devolverStock;
    }
}
