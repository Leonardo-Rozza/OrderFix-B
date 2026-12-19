package com.leonardorozza.mvgrreparacionesbackend.service;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.repuesto.RepuestoRequestDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.repuesto.RepuestoResponseDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;

public interface RepuestoService {

    RepuestoResponseDTO crear(RepuestoRequestDTO request);

    RepuestoResponseDTO actualizar(Long id, RepuestoRequestDTO request);

    RepuestoResponseDTO obtenerPorId(Long id);

    Page<RepuestoResponseDTO> listar(String q, Pageable pageable);

    List<RepuestoResponseDTO> listarPorReparacion(Long reparacionId);

    void eliminar(Long id);

    /** ADMIN only (gated in the controller). Sets the unit cost of a part in any repair state; nothing else changes. */
    RepuestoResponseDTO actualizarCosto(Long id, BigDecimal costo);

    /**
     * Cancelling an order: returns to stock the quantity of every inventory part of the (already locked) order,
     * except {@code sinDevolver}, and marks them returned. Must run inside the cancelling transaction.
     * Rejects with 400 an id that is not an inventory part of this order.
     */
    void devolverStockPorCancelacion(Long reparacionId, Collection<Long> sinDevolver);

}
