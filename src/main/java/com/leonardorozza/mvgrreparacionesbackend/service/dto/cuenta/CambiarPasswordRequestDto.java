package com.leonardorozza.mvgrreparacionesbackend.service.dto.cuenta;

import com.leonardorozza.mvgrreparacionesbackend.shared.PasswordBytes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CambiarPasswordRequestDto(
        @NotBlank String passwordActual,
        @NotBlank @Size(min = 6) @PasswordBytes String nuevaPassword
) {}
