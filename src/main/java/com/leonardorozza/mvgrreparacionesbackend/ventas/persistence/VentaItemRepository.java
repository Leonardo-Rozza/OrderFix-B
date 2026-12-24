package com.leonardorozza.mvgrreparacionesbackend.ventas.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface VentaItemRepository extends JpaRepository<VentaItem, Long> {

    boolean existsByArticuloIdAndTallerId(Long articuloId, Long tallerId);

    /** IDs of the given articles that were sold at least once: one query for a whole page. */
    @Query("SELECT DISTINCT i.articulo.id FROM VentaItem i WHERE i.articulo.id IN :ids AND i.taller.id = :tallerId")
    List<Long> idsArticulosVendidos(@Param("ids") Collection<Long> ids, @Param("tallerId") Long tallerId);

    /** The lines of a page of sales in one query. */
    @Query("SELECT i FROM VentaItem i WHERE i.venta.id IN :ventaIds ORDER BY i.venta.id, i.posicion")
    List<VentaItem> deVentas(@Param("ventaIds") Collection<Long> ventaIds);
}
