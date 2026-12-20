package com.leonardorozza.mvgrreparacionesbackend.reparaciones.http;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.leonardorozza.mvgrreparacionesbackend.service.finanzas.GananciaOrden;

/**
 * Vista autenticada de detalle: todos los campos de {@link ReparacionResponse} (aplanados en el JSON)
 * más las credenciales de acceso descifradas. Es la única salida que las contiene; {@code toString}
 * las omite para que no lleguen a los logs.
 */
public record ReparacionDetalleResponse(
        @JsonUnwrapped ReparacionResponse orden,
        String patronDesbloqueo,
        String pinDesbloqueo,
        /** Profit of the repair after the cost of its parts; null unless the caller is an ADMIN. */
        GananciaOrden ganancia,
        /** The last customer notice since the order entered its current state; null when nobody told the customer. */
        AvisoResponse ultimoAviso
) {

    @Override
    public String toString() {
        return "ReparacionDetalleResponse[id=" + orden.id() + "]";
    }
}
