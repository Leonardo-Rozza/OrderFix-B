package com.leonardorozza.mvgrreparacionesbackend.reparaciones.http;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Reclamo en garantía: el cliente vuelve por (idealmente) el mismo problema.
 * Crea una reparación nueva vinculada a la original.
 */
public record GarantiaReclamoRequest(@NotBlank @Size(max = 255) String descripcionProblema) {
}
