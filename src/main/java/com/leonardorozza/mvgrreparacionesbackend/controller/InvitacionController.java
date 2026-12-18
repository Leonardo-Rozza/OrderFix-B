package com.leonardorozza.mvgrreparacionesbackend.controller;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.cuenta.AceptarInvitacionRequestDto;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.InvitacionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/auth/invitacion")
@RequiredArgsConstructor
@Tag(name = "Login", description = "Inicio de sesion")
public class InvitacionController {

    private final InvitacionService invitacionService;

    @Operation(summary = "Aceptar la invitación de empleado: elige la contraseña y confirma el email (un solo uso, vence en 7 días)")
    @PostMapping("/aceptar")
    public ResponseEntity<Map<String, String>> aceptar(@Valid @RequestBody AceptarInvitacionRequestDto request) {
        invitacionService.aceptar(request.token(), request.nuevaPassword());
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(Map.of("message", "Listo, elegiste tu contraseña. Ya podés iniciar sesión."));
    }
}
