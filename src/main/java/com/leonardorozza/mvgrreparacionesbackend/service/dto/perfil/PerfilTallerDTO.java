package com.leonardorozza.mvgrreparacionesbackend.service.dto.perfil;

public record PerfilTallerDTO(
        Long id,
        String nombre,
        String telefono,
        boolean empleadosVenCajaDelDia
) {
}
