package com.leonardorozza.mvgrreparacionesbackend.service.dto;

/**
 * What the public link shows once the repair has been closed for more than 30 days: no device, dates or
 * budget, only the code and how to reach the workshop. {@code finalizada} is always true.
 */
public record SeguimientoFinalizadoDTO(
        String codigo,
        boolean finalizada,
        String taller,
        String tallerTelefono
) implements SeguimientoRespuesta {
    public SeguimientoFinalizadoDTO(String codigo, String taller, String tallerTelefono) {
        this(codigo, true, taller, tallerTelefono);
    }
}
