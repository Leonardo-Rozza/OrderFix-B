package com.leonardorozza.mvgrreparacionesbackend.controller;

import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.perfil.PerfilResponseDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.PerfilService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.perfil.ActualizarPerfilRequestDto;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/perfil")
@RequiredArgsConstructor
@Tag(name = "Perfil", description = "Identidad del usuario y taller autenticados")
public class PerfilController {

    private final PerfilService perfilService;

    @Operation(summary = "Obtener el perfil del usuario y su taller")
    @GetMapping
    public ResponseEntity<PerfilResponseDTO> obtener(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal) {
        return ResponseEntity.ok().header("Cache-Control", "private, no-store")
                .header("X-Content-Type-Options", "nosniff").body(perfilService.obtener(principal));
    }

    @Operation(summary = "Editar el propio nombre visible (cualquier usuario autenticado)")
    @PatchMapping
    public ResponseEntity<PerfilResponseDTO> actualizar(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestBody ActualizarPerfilRequestDto request) {
        return ResponseEntity.ok().header("Cache-Control", "private, no-store")
                .header("X-Content-Type-Options", "nosniff")
                .body(perfilService.actualizarNombre(principal, request.username()));
    }
}
