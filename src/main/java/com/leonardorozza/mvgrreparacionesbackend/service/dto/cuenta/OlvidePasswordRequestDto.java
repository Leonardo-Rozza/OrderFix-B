package com.leonardorozza.mvgrreparacionesbackend.service.dto.cuenta;

import com.leonardorozza.mvgrreparacionesbackend.shared.EmailNormalizer;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record OlvidePasswordRequestDto(
        @NotBlank @Email String email
) {
    public OlvidePasswordRequestDto {
        email = EmailNormalizer.normalize(email);
    }
}
