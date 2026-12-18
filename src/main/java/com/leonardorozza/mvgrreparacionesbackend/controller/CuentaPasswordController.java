package com.leonardorozza.mvgrreparacionesbackend.controller;

import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.AuthResponseDto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.cuenta.CambiarPasswordRequestDto;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.CambioPasswordService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/cuenta/password")
@RequiredArgsConstructor
@Tag(name = "Perfil", description = "Identidad del usuario y taller autenticados")
public class CuentaPasswordController {

    private final CambioPasswordService cambioPasswordService;

    @Operation(summary = "Cambiar la propia contraseña. Cierra las demás sesiones y devuelve una sesión nueva; "
            + "400 PASSWORD_ACTUAL_INCORRECTA si la actual no coincide")
    @PostMapping
    public ResponseEntity<AuthResponseDto> cambiar(@AuthenticationPrincipal AuthenticatedUserPrincipal principal,
                                                   @Valid @RequestBody CambiarPasswordRequestDto request) {
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(cambioPasswordService.cambiar(principal, request.passwordActual(), request.nuevaPassword()));
    }
}
