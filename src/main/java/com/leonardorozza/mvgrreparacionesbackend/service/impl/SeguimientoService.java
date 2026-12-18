package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureBlockedException;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureGate;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.SeguimientoPublicoDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.SeguimientoFinalizadoDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.SeguimientoRespuesta;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * Consulta pública del estado de una reparación por su código de seguimiento.
 * No requiere autenticación ni filtra por taller (el código es el secreto).
 */
@Service
@RequiredArgsConstructor
public class SeguimientoService {

    private final ReparacionRepository reparacionRepository;
    private final PresupuestoService presupuestoService;
    private final WorkshopClosureGate closureGate;

    @Transactional(readOnly = true)
    public SeguimientoRespuesta consultar(String codigo) {
        Reparacion r = reparacionRepository.findByCodigoSeguimientoAndTallerActivoTrue(CodigoSeguimiento.normalizar(codigo))
                .orElseThrow(() -> new ResourceNotFoundException("No encontramos una reparación con ese código."));

        try {
            closureGate.requireOperational(r.getTaller().getId());
        } catch (WorkshopClosureBlockedException closed) {
            throw new ResourceNotFoundException("No encontramos una reparación con ese código.");
        }

        if (r.linkPublicoVencido(LocalDateTime.now())) {
            return new SeguimientoFinalizadoDTO(
                    r.getCodigoSeguimiento(), r.getTaller().getNombre(), r.getTaller().getTelefono());
        }

        return new SeguimientoPublicoDTO(
                r.getCodigoSeguimiento(),
                r.getEstado(),
                r.getEquipo().getMarca(),
                r.getEquipo().getModelo(),
                r.getTaller().getNombre(),
                r.getTaller().getTelefono(),
                r.getFechaIngreso(),
                r.getFechaEstimadaEntrega(),
                false,
                presupuestoService.ultimoDeReparacion(r.getId())
        );
    }
}
