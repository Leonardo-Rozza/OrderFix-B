package com.leonardorozza.mvgrreparacionesbackend.controller;

import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.perfil.PerfilResponseDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.taller.ActualizarTelefonoTallerRequestDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.PerfilService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/taller/telefono")
@RequiredArgsConstructor
@Tag(name = "Perfil", description = "Identidad del usuario y taller autenticados")
public class TallerTelefonoController {

    private final PerfilService perfilService;

    @Operation(summary = "Editar el teléfono público del taller (solo ADMIN)")
    @PreAuthorize("hasRole('ADMIN')")
    @PatchMapping
    public ResponseEntity<PerfilResponseDTO> actualizar(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestBody ActualizarTelefonoTallerRequestDTO request) {
        return ResponseEntity.ok().header("Cache-Control", "private, no-store")
                .header("X-Content-Type-Options", "nosniff")
                .body(perfilService.actualizarTelefonoTaller(principal, request.telefono()));
    }
}
