package com.leonardorozza.mvgrreparacionesbackend.service.dto;

import jakarta.validation.constraints.Size;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.shared.EmailNormalizer;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record LoginRequestDto(
        @NotBlank @Email @Size(max = 254) @Texto String email,
        @NotBlank String password
) {
    public LoginRequestDto {
        email = EmailNormalizer.normalize(email);
    }
}
