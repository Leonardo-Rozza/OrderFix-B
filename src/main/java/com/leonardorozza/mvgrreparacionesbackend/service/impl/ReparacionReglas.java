package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TransicionesEstado;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.CobroRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.PresupuestoRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.RepuestoRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.reparacion.ReparacionResponseDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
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

    /** Completa {@code editable}, {@code eliminable} y {@code transicionesPermitidas} de cada DTO. */
    public void aplicar(List<? extends ReparacionResponseDTO> dtos) {
        if (dtos.isEmpty()) {
            return;
        }
        // Solo una orden recién ingresada puede borrarse: las demás no necesitan consultar el historial.
        List<Long> candidatas = dtos.stream()
                .filter(d -> d.getEstado() == EstadoReparacion.INGRESADO)
                .map(ReparacionResponseDTO::getId)
                .toList();
        Set<Long> conHistorial = new HashSet<>();
        if (!candidatas.isEmpty()) {
            Long tallerId = tenantService.currentTallerId();
            conHistorial.addAll(cobroRepository.idsReparacionConCobros(candidatas, tallerId));
            conHistorial.addAll(presupuestoRepository.idsReparacionConPresupuestos(candidatas, tallerId));
            conHistorial.addAll(repuestoRepository.idsReparacionConRepuestos(candidatas, tallerId));
        }
        for (ReparacionResponseDTO dto : dtos) {
            EstadoReparacion estado = dto.getEstado();
            dto.setEditable(!estado.esCerrado());
            dto.setEliminable(estado == EstadoReparacion.INGRESADO && !conHistorial.contains(dto.getId()));
            dto.setTransicionesPermitidas(TransicionesEstado.destinos(estado));
        }
    }

    public void aplicar(ReparacionResponseDTO dto) {
        aplicar(List.of(dto));
    }
}
