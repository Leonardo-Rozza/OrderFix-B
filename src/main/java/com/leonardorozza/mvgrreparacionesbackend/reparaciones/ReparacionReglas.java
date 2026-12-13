package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.CobroRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.PresupuestoRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.RepuestoRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Expone a la UI las reglas que ya se aplican en el servidor (qué se puede editar, borrar y a qué
 * estados se puede pasar), calculadas en lote: tres queries como máximo para toda la lista.
 */
@Component
@RequiredArgsConstructor
public class ReparacionReglas {

    private final CobroRepository cobroRepository;
    private final PresupuestoRepository presupuestoRepository;
    private final RepuestoRepository repuestoRepository;
    private final TenantService tenantService;

    /** Lo que la UI necesita saber de una orden: qué puede hacer el usuario con ella. */
    public record ReglasOrden(boolean editable, boolean eliminable, List<EstadoReparacion> transicionesPermitidas) {
    }

    /** Calcula las reglas de cada orden (por id), en lote. */
    public Map<Long, ReglasOrden> evaluar(List<Reparacion> ordenes) {
        if (ordenes.isEmpty()) {
            return Map.of();
        }
        // Solo una orden recién ingresada puede borrarse: las demás no necesitan consultar el historial.
        List<Long> candidatas = ordenes.stream()
                .filter(o -> o.getEstado() == EstadoReparacion.INGRESADO)
                .map(Reparacion::getId)
                .toList();
        Set<Long> conHistorial = conHistorial(candidatas, candidatas.isEmpty() ? null : tenantService.currentTallerId());
        Map<Long, ReglasOrden> reglas = new HashMap<>();
        for (Reparacion orden : ordenes) {
            EstadoReparacion estado = orden.getEstado();
            reglas.put(orden.getId(), new ReglasOrden(
                    !estado.esCerrado(),
                    estado == EstadoReparacion.INGRESADO && !conHistorial.contains(orden.getId()),
                    TransicionesEstado.destinos(estado)));
        }
        return reglas;
    }

    /**
     * Única definición de "tiene historial" para la baja: algún cobro (anulado o no), presupuesto o
     * repuesto de la orden, dentro del taller. La usan la lista (campo {@code eliminable}) y el borrado.
     */
    public Set<Long> conHistorial(List<Long> ids, Long tallerId) {
        Set<Long> conHistorial = new HashSet<>();
        if (!ids.isEmpty()) {
            conHistorial.addAll(cobroRepository.idsReparacionConCobros(ids, tallerId));
            conHistorial.addAll(presupuestoRepository.idsReparacionConPresupuestos(ids, tallerId));
            conHistorial.addAll(repuestoRepository.idsReparacionConRepuestos(ids, tallerId));
        }
        return conHistorial;
    }

    public ReglasOrden evaluar(Reparacion orden) {
        return evaluar(List.of(orden)).get(orden.getId());
    }
}
