package com.leonardorozza.mvgrreparacionesbackend.equipos.http;

import com.leonardorozza.mvgrreparacionesbackend.equipos.EquipoTipo;
import com.leonardorozza.mvgrreparacionesbackend.equipos.EquipoService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/equipos")
@RequiredArgsConstructor
@Tag(name = "Equipos", description = "Gestión de equipos de clientes")
public class EquipoController {

    private final EquipoService equipoService;

    @PostMapping
    @Operation(summary = "Crear un equipo")
    public ResponseEntity<EquipoResponse> crear(@Valid @RequestBody EquipoRequest dto) {
        return ResponseEntity.status(HttpStatus.CREATED).body(equipoService.crear(dto));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Actualizar un equipo")
    public ResponseEntity<EquipoResponse> actualizar(
            @PathVariable Long id,
            @Valid @RequestBody EquipoRequest dto
    ) {
        return ResponseEntity.ok(equipoService.actualizar(id, dto));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Obtener equipo por ID")
    public ResponseEntity<EquipoResponse> obtenerPorId(@PathVariable Long id) {
        return ResponseEntity.ok(equipoService.obtenerPorId(id));
    }

    @GetMapping
    @Operation(summary = "Listar equipos (paginado). Búsqueda por marca/modelo/serie/IMEI con ?q= y filtro exacto ?tipo=")
    public ResponseEntity<Page<EquipoResponse>> listar(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) EquipoTipo tipo,
            @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(equipoService.listar(q, tipo, pageable));
    }

    @GetMapping("/cliente/{clienteId}")
    @Operation(summary = "Listar equipos por cliente")
    public ResponseEntity<List<EquipoResponse>> listarPorCliente(@PathVariable Long clienteId) {
        return ResponseEntity.ok(equipoService.listarPorCliente(clienteId));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Eliminar un equipo por ID (solo ADMIN)")
    public ResponseEntity<Void> eliminar(@PathVariable Long id) {
        equipoService.eliminar(id);
        return ResponseEntity.noContent().build();
    }
}
