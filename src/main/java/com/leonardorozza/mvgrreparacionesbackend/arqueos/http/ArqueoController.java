package com.leonardorozza.mvgrreparacionesbackend.arqueos.http;

import com.leonardorozza.mvgrreparacionesbackend.arqueos.ArqueoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/arqueos")
@RequiredArgsConstructor
@Tag(name = "Cierre de caja", description = "Contar el efectivo y compararlo con lo registrado")
public class ArqueoController {

    private final ArqueoService arqueoService;

    @Operation(summary = "Efectivo desde el último cierre. Un empleado no ve cuánto tendría que haber")
    @GetMapping("/actual")
    public CajaActual actual() {
        return arqueoService.actual();
    }

    @Operation(summary = "Historial, del más nuevo al más viejo. Un empleado ve solo los suyos de hoy, sin el resultado")
    @GetMapping
    public Page<ArqueoResponse> listar(@PageableDefault(size = 20) Pageable pageable) {
        return arqueoService.listar(pageable);
    }

    @Operation(summary = "Empezar (o volver a empezar) con el efectivo que hay ahora. Solo un ADMIN")
    @PostMapping("/inicio")
    @ResponseStatus(HttpStatus.CREATED)
    public ArqueoResponse empezar(@Valid @RequestBody ArqueoInicioRequest request) {
        return arqueoService.empezar(request);
    }

    @Operation(summary = "Cerrar la caja con el efectivo contado")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ArqueoResponse cerrar(@Valid @RequestBody ArqueoRequest request) {
        return arqueoService.cerrar(request);
    }

    @Operation(summary = "Anular el último: un ADMIN siempre; quien lo registró, durante los primeros minutos")
    @PostMapping("/{id}/anulacion")
    public ArqueoResponse anular(@PathVariable Long id, @Valid @RequestBody ArqueoAnulacionRequest request) {
        return arqueoService.anular(id, request.motivo());
    }
}
