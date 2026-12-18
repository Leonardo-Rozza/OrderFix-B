package com.leonardorozza.mvgrreparacionesbackend.service.dto.cuenta;

import com.leonardorozza.mvgrreparacionesbackend.shared.PasswordBytes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AceptarInvitacionRequestDto(
        @NotBlank String token,
        @NotBlank @Size(min = 6) @PasswordBytes String nuevaPassword
) {}
