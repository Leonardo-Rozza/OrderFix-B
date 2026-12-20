package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.security.RolActual;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Articulo;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Repuesto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.ArticuloRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.CobroRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.ReparacionReglas.ReglasOrden;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.ReparacionDetalleResponse;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.ReparacionResponse;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import com.leonardorozza.mvgrreparacionesbackend.service.finanzas.GananciaOrden;
import com.leonardorozza.mvgrreparacionesbackend.service.security.DeviceCredentialCipher;
import com.leonardorozza.mvgrreparacionesbackend.service.precios.PreciosService;
import com.leonardorozza.mvgrreparacionesbackend.service.precios.PreciosContexto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Arma las respuestas de reparación: datos de la orden + estado de pago (cobros) + reglas de UI.
 * Las listas se resuelven en lote (una consulta de cobros y tres de reglas como máximo), sin N+1.
 */
@Component
@RequiredArgsConstructor
public class ReparacionAssembler {

    private final CobroRepository cobroRepository;
    private final ReparacionReglas reglas;
    private final DeviceCredentialCipher deviceCredentialCipher;
    private final BusinessCalendar businessCalendar;
    private final ArticuloRepository articuloRepository;
    private final PreciosService preciosService;
    private final AvisoService avisos;

    public ReparacionResponse responder(Reparacion reparacion) {
        return ReparacionMapper.toResponse(
                reparacion,
                cobroRepository.sumByReparacionId(reparacion.getId()),
                reglas.evaluar(reparacion),
                businessCalendar.hoy());
    }

    public List<ReparacionResponse> responder(List<Reparacion> reparaciones) {
        if (reparaciones.isEmpty()) {
            return List.of();
        }
        List<Long> ids = reparaciones.stream().map(Reparacion::getId).toList();
        Map<Long, BigDecimal> cobrados = new HashMap<>();
        for (Object[] row : cobroRepository.sumByReparacionIds(ids)) {
            cobrados.put((Long) row[0], toBigDecimal(row[1]));
        }
        Map<Long, ReglasOrden> reglasPorOrden = reglas.evaluar(reparaciones);
        LocalDate hoy = businessCalendar.hoy();
        return reparaciones.stream()
                .map(r -> ReparacionMapper.toResponse(
                        r, cobrados.getOrDefault(r.getId(), BigDecimal.ZERO), reglasPorOrden.get(r.getId()), hoy))
                .toList();
    }

    /** Descifra exclusivamente para el detalle autenticado y tenant-safe. */
    public ReparacionDetalleResponse detallar(Reparacion reparacion) {
        ReparacionResponse orden = responder(reparacion);
        String patron = null;
        String pin = null;
        if (reparacion.getEstado() != EstadoReparacion.ENTREGADO) {
            patron = deviceCredentialCipher.decryptPattern(
                    reparacion.getPatronDesbloqueoCifrado(), reparacion.getId());
            pin = deviceCredentialCipher.decryptPin(
                    reparacion.getPinDesbloqueoCifrado(), reparacion.getId());
        }
        return ReparacionMapper.toDetalle(orden, patron, pin, RolActual.esAdmin() ? ganancia(reparacion) : null,
                avisos.ultimoAvisoDe(reparacion));
    }

    /** Profit of the repair; the articles behind parts without cost are read in one query, not one per part. */
    private GananciaOrden ganancia(Reparacion reparacion) {
        List<Repuesto> repuestos = reparacion.getRepuestos() == null ? List.of() : reparacion.getRepuestos();
        List<Long> articuloIds = repuestos.stream()
                .filter(r -> !r.isStockDevuelto() && r.getCosto() == null && r.getArticulo() != null)
                .map(r -> r.getArticulo().getId())
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, BigDecimal> costoPorArticulo = new HashMap<>();
        if (!articuloIds.isEmpty()) {
            Long tallerId = reparacion.getTaller().getId();
            PreciosContexto precios = preciosService.contexto(tallerId); // the rate, resolved once for every part
            for (Articulo articulo : articuloRepository.findAllByIdsAndTallerId(articuloIds, tallerId)) {
                costoPorArticulo.put(articulo.getId(), precios.costoEnPesos(articulo));
            }
        }
        return GananciaOrden.calcular(
                reparacion.calcularTotal(),
                repuestos,
                r -> r.getArticulo() == null ? null : costoPorArticulo.get(r.getArticulo().getId()));
    }

    private static BigDecimal toBigDecimal(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        return value instanceof BigDecimal b ? b : new BigDecimal(value.toString());
    }
}
