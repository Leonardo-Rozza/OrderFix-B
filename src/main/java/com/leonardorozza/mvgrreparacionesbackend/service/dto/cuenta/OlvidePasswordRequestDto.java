package com.leonardorozza.mvgrreparacionesbackend.service.dto.cuenta;

import jakarta.validation.constraints.Size;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.shared.EmailNormalizer;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record OlvidePasswordRequestDto(
        @NotBlank @Email @Size(max = 254) @Texto String email
) {
    public OlvidePasswordRequestDto {
        email = EmailNormalizer.normalize(email);
    }
}
