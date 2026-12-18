package com.leonardorozza.mvgrreparacionesbackend.controller;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.SeguimientoRespuesta;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.presupuesto.PresupuestoPublicoDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.PresupuestoService;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.SeguimientoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import jakarta.validation.Valid;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.presupuesto.ResponderPresupuestoRequestDTO;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/seguimiento")
@RequiredArgsConstructor
@Tag(name = "Seguimiento", description = "Consulta pública del estado de una reparación (sin login)")
public class SeguimientoController {

    private final SeguimientoService seguimientoService;
    private final PresupuestoService presupuestoService;

    @Operation(summary = "Consultar estado por código de seguimiento (público)")
    @GetMapping("/{codigo}")
    public ResponseEntity<SeguimientoRespuesta> consultar(@PathVariable String codigo) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(seguimientoService.consultar(codigo));
    }

    @Operation(summary = "El cliente aprueba el presupuesto pendiente (público)")
    @PostMapping("/{codigo}/presupuesto/aprobar")
    public ResponseEntity<PresupuestoPublicoDTO> aprobar(@PathVariable String codigo,
            @Valid @RequestBody ResponderPresupuestoRequestDTO request) {
        return ResponseEntity.ok(presupuestoService.responderPorCodigo(codigo, request.presupuestoId(), true));
    }

    @Operation(summary = "El cliente rechaza el presupuesto pendiente (público)")
    @PostMapping("/{codigo}/presupuesto/rechazar")
    public ResponseEntity<PresupuestoPublicoDTO> rechazar(@PathVariable String codigo,
            @Valid @RequestBody ResponderPresupuestoRequestDTO request) {
        return ResponseEntity.ok(presupuestoService.responderPorCodigo(codigo, request.presupuestoId(), false));
    }
}
