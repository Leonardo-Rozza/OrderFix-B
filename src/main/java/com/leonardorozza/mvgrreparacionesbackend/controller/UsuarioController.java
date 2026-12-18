package com.leonardorozza.mvgrreparacionesbackend.controller;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.usuario.ActualizarUsuarioRequestDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.usuario.CrearUsuarioRequestDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.usuario.UsuarioResponseDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.UsuarioService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/usuarios")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Usuarios", description = "Gestión de empleados del taller (solo ADMIN)")
public class UsuarioController {

    private final UsuarioService usuarioService;

    @Operation(summary = "Crear un empleado (siempre con rol USER)")
    @PostMapping
    public ResponseEntity<UsuarioResponseDTO> crear(@Valid @RequestBody CrearUsuarioRequestDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(usuarioService.crear(request));
    }

    @Operation(summary = "Listar los usuarios del taller")
    @GetMapping
    public ResponseEntity<List<UsuarioResponseDTO>> listar() {
        return ResponseEntity.ok(usuarioService.listar());
    }

    @Operation(summary = "Obtener un usuario por ID")
    @GetMapping("/{id}")
    public ResponseEntity<UsuarioResponseDTO> obtener(@PathVariable Long id) {
        return ResponseEntity.ok(usuarioService.obtener(id));
    }

    @Operation(summary = "Activar o desactivar un empleado, editar su nombre o corregir el email mientras esté pendiente; el rol es inmutable")
    @PatchMapping("/{id}")
    public ResponseEntity<UsuarioResponseDTO> actualizar(
            @PathVariable Long id,
            @Valid @RequestBody ActualizarUsuarioRequestDTO request) {
        return ResponseEntity.ok(usuarioService.actualizar(id, request));
    }

    @Operation(summary = "Reenviar la invitación a un empleado pendiente (invalida las anteriores)")
    @PostMapping("/{id}/invitacion")
    public ResponseEntity<Void> reenviarInvitacion(@PathVariable Long id) {
        usuarioService.reenviarInvitacion(id);
        return ResponseEntity.ok().build();
    }
}
