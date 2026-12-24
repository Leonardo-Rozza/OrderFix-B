package com.leonardorozza.mvgrreparacionesbackend.ventas.http;

import com.leonardorozza.mvgrreparacionesbackend.ventas.VentaService;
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
@RequestMapping("/api/ventas")
@RequiredArgsConstructor
@Tag(name = "Ventas", description = "Ventas de mostrador")
public class VentaController {

    private final VentaService ventaService;

    @Operation(summary = "Registrar una venta: descuenta el stock y registra el cobro")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public VentaResponse vender(@Valid @RequestBody VentaRequest request) {
        return ventaService.vender(request);
    }

    @Operation(summary = "Listar ventas del período (hoy por defecto). Un empleado ve solo las suyas de hoy")
    @GetMapping
    public Page<VentaResponse> listar(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            @PageableDefault(size = 20) Pageable pageable) {
        return ventaService.listar(desde, hasta, pageable);
    }

    @Operation(summary = "Ver una venta")
    @GetMapping("/{id}")
    public VentaResponse obtener(@PathVariable Long id) {
        return ventaService.obtener(id);
    }

    @Operation(summary = "Anular una venta: un ADMIN siempre; quien vendió, durante los primeros minutos")
    @PostMapping("/{id}/anulacion")
    public VentaResponse anular(@PathVariable Long id, @Valid @RequestBody VentaAnulacionRequest request) {
        return ventaService.anular(id, request);
    }
}
