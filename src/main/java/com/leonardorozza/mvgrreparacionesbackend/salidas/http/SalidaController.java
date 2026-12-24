package com.leonardorozza.mvgrreparacionesbackend.salidas.http;

import com.leonardorozza.mvgrreparacionesbackend.salidas.SalidaService;
import com.leonardorozza.mvgrreparacionesbackend.salidas.persistence.CategoriaSalida;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/salidas")
@RequiredArgsConstructor
@Tag(name = "Salidas", description = "Gastos, compras y retiros del taller")
public class SalidaController {

    private final SalidaService salidaService;

    @Operation(summary = "Registrar una salida. Los sueldos y los retiros, y un día anterior, solo un ADMIN")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SalidaResponse registrar(@Valid @RequestBody SalidaRequest request) {
        return salidaService.registrar(request);
    }

    @Operation(summary = "Listar salidas del período (hoy por defecto). Un empleado ve solo las suyas de hoy")
    @GetMapping
    public Page<SalidaResponse> listar(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            @RequestParam(required = false) CategoriaSalida categoria,
            @PageableDefault(size = 20) Pageable pageable) {
        return salidaService.listar(desde, hasta, categoria, pageable);
    }

    @Operation(summary = "Totales del período por categoría y por método, sin las anuladas. Solo un ADMIN")
    @GetMapping("/resumen")
    public SalidasResumen resumen(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return salidaService.resumen(desde, hasta);
    }

    @Operation(summary = "Ver una salida")
    @GetMapping("/{id}")
    public SalidaResponse obtener(@PathVariable Long id) {
        return salidaService.obtener(id);
    }

    @Operation(summary = "Anular una salida: un ADMIN siempre; quien la registró, durante los primeros minutos")
    @PostMapping("/{id}/anulacion")
    public SalidaResponse anular(@PathVariable Long id, @Valid @RequestBody SalidaAnulacionRequest request) {
        return salidaService.anular(id, request.motivo());
    }
}
