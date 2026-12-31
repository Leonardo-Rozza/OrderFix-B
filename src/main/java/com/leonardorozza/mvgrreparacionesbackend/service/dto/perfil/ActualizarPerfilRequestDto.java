package com.leonardorozza.mvgrreparacionesbackend.service.dto.perfil;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Edición del propio nombre visible; el email y el rol no se editan desde el perfil. */
public record ActualizarPerfilRequestDto(
        @NotBlank @Size(max = 50) @Texto String username
) {}
