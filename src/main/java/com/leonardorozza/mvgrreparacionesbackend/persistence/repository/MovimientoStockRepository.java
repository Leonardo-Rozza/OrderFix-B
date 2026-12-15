package com.leonardorozza.mvgrreparacionesbackend.persistence.repository;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.MovimientoStock;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario.MovimientoStockResponseDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface MovimientoStockRepository extends JpaRepository<MovimientoStock, Long> {

    /** Newest first. Projects straight into the DTO: no entity graph, no N+1. The pageable must be unsorted. */
    @Query(value = """
            SELECT new com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario.MovimientoStockResponseDTO(
                m.id, m.tipo, m.delta, m.stockResultante, m.motivo, r.id, r.numeroOrden, m.usuarioNombre, m.createdAt)
            FROM MovimientoStock m LEFT JOIN m.reparacion r
            WHERE m.taller.id = :tallerId AND m.articulo.id = :articuloId
            ORDER BY m.createdAt DESC, m.id DESC
            """,
            countQuery = """
            SELECT COUNT(m) FROM MovimientoStock m
            WHERE m.taller.id = :tallerId AND m.articulo.id = :articuloId
            """)
    Page<MovimientoStockResponseDTO> historial(
            @Param("tallerId") Long tallerId, @Param("articuloId") Long articuloId, Pageable pageable);
}
