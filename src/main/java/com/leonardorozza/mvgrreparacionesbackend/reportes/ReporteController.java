package com.leonardorozza.mvgrreparacionesbackend.reportes;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/reportes")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Reportes", description = "Qué se vende, qué volver a comprar y qué no se mueve (solo ADMIN)")
public class ReporteController {

    private final ReporteProductosService productosService;
    private final ReposicionService reposicionService;

    @Operation(summary = "Productos vendidos en el mostrador entre dos días (incluidos), comparados con el período anterior")
    @GetMapping("/productos")
    public ReporteProductosResponse productos(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            @RequestParam(required = false) Long articuloId,
            @RequestParam(required = false) String categoria,
            @RequestParam(defaultValue = "false") boolean sinCategoria) {
        return productosService.obtener(desde, hasta, new FiltroReporte(articuloId, categoria, sinCategoria));
    }

    @Operation(summary = "Qué volver a comprar, para cuándo y qué no se mueve, según los últimos 60 días. "
            + "demora: días que tarda el proveedor")
    @GetMapping("/reposicion")
    public ReposicionResponse reposicion(
            @RequestParam(defaultValue = "7") int demora,
            @RequestParam(required = false) Long articuloId,
            @RequestParam(required = false) String categoria,
            @RequestParam(defaultValue = "false") boolean sinCategoria) {
        return reposicionService.obtener(demora, new FiltroReporte(articuloId, categoria, sinCategoria));
    }
}
