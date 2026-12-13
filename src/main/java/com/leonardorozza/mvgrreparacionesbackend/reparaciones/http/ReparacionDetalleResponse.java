package com.leonardorozza.mvgrreparacionesbackend.reparaciones.http;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * Vista autenticada de detalle: todos los campos de {@link ReparacionResponse} (aplanados en el JSON)
 * más las credenciales de acceso descifradas. Es la única salida que las contiene; {@code toString}
 * las omite para que no lleguen a los logs.
 */
public record ReparacionDetalleResponse(
        @JsonUnwrapped ReparacionResponse orden,
        String patronDesbloqueo,
        String pinDesbloqueo
) {

    @Override
    public String toString() {
        return "ReparacionDetalleResponse[id=" + orden.id() + "]";
    }
}
