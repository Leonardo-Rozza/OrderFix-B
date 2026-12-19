package com.leonardorozza.mvgrreparacionesbackend.controller;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.GananciaMensualResponseDto;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.GananciaMensualService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ganancias")
@RequiredArgsConstructor
@Tag(name = "Ganancias", description = "Resumen mensual de lo trabajado y ganado, contra la inflación (solo ADMIN)")
public class GananciaController {

    private final GananciaMensualService service;

    @Operation(summary = "Resumen del mes (por defecto, el actual). Formato: ?mes=AAAA-MM")
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping
    public ResponseEntity<GananciaMensualResponseDto> mes(@RequestParam(required = false) String mes) {
        return ResponseEntity.ok(service.obtener(mes));
    }
}
