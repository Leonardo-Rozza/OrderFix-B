package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;

/** Errores con código de la funcionalidad, compartidos por sus servicios. */
final class ReparacionErrores {

    private ReparacionErrores() {
    }

    static ResourceNotFoundException reparacionNoEncontrada(Long id) {
        return new ResourceNotFoundException(
                "REPARACION_NO_ENCONTRADA", "Reparación no encontrada con ID: " + id);
    }

    static ConflictException ordenCerrada(EstadoReparacion estado) {
        return new ConflictException("REPARACION_CERRADA", estado.mensajeOrdenCerrada());
    }
}
