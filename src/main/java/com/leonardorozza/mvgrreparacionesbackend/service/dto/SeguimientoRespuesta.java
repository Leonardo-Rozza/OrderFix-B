package com.leonardorozza.mvgrreparacionesbackend.service.dto;

/** Body of the public tracking read: the full view, or the notice shown once the link has expired. */
public sealed interface SeguimientoRespuesta permits SeguimientoPublicoDTO, SeguimientoFinalizadoDTO {
    String codigo();

    boolean finalizada();
}
