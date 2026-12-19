package com.leonardorozza.mvgrreparacionesbackend.controller;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.precios.PreciosConfigRequestDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.precios.PreciosConfigResponseDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.precios.PreciosService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/precios")
@RequiredArgsConstructor
@Tag(name = "Precios", description = "Dólar y recargo del taller para el precio sugerido (solo ADMIN)")
public class PreciosController {

    private final PreciosService service;

    @Operation(summary = "Dólar en uso, último dólar oficial, dólar propio y recargo")
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/config")
    public ResponseEntity<PreciosConfigResponseDTO> obtener() {
        return ResponseEntity.ok(service.obtener());
    }

    @Operation(summary = "Guardar dólar propio y recargo (null borra el valor)")
    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/config")
    public ResponseEntity<PreciosConfigResponseDTO> actualizar(@Valid @RequestBody PreciosConfigRequestDTO request) {
        return ResponseEntity.ok(service.actualizar(request));
    }
}
