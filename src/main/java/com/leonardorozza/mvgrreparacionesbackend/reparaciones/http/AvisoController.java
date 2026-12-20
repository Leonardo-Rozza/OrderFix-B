package com.leonardorozza.mvgrreparacionesbackend.reparaciones.http;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.AvisoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Customer notices. Every employee can use them (no role restriction on purpose); nothing here carries money. */
@RestController
@RequestMapping("/api/reparaciones")
@RequiredArgsConstructor
@Tag(name = "Avisos al cliente", description = "A quién falta avisarle y el registro de cada aviso")
public class AvisoController {

    private final AvisoService avisos;

    @Operation(summary = "Clientes por avisar (paginado, la espera más vieja primero)")
    @GetMapping("/avisos-pendientes")
    public ResponseEntity<Page<AvisoPendienteResponse>> pendientes(@PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(avisos.pendientes(pageable));
    }

    @Operation(summary = "Registrar que se le avisó al cliente y armar el mensaje de WhatsApp en un solo paso")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Aviso registrado"),
            @ApiResponse(responseCode = "400", description = "Canal inválido (EMAIL lo registra el sistema)"),
            @ApiResponse(responseCode = "404", description = "Reparación no encontrada"),
            @ApiResponse(responseCode = "409", description = "CLIENTE_SIN_TELEFONO: WhatsApp sin teléfono")
    })
    @PostMapping("/{id}/avisos")
    public ResponseEntity<AvisoRegistradoResponse> registrar(@PathVariable Long id, @Valid @RequestBody AvisoRequest request) {
        return ResponseEntity.status(201).body(avisos.registrar(id, request.canal()));
    }

    @Operation(summary = "Deshacer un aviso (no el que mandó el sistema por email)")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Aviso deshecho"),
            @ApiResponse(responseCode = "404", description = "La reparación o el aviso no existen en este taller"),
            @ApiResponse(responseCode = "409", description = "AVISO_NO_REVERSIBLE: lo mandó el sistema")
    })
    @DeleteMapping("/{id}/avisos/{avisoId}")
    public ResponseEntity<Void> deshacer(@PathVariable Long id, @PathVariable Long avisoId) {
        avisos.deshacer(id, avisoId);
        return ResponseEntity.noContent().build();
    }
}
