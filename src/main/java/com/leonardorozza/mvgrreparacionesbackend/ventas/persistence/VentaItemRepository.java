package com.leonardorozza.mvgrreparacionesbackend.ventas.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface VentaItemRepository extends JpaRepository<VentaItem, Long> {

    boolean existsByArticuloIdAndTallerId(Long articuloId, Long tallerId);

    /** IDs of the given articles that were sold at least once: one query for a whole page. */
    @Query("SELECT DISTINCT i.articulo.id FROM VentaItem i WHERE i.articulo.id IN :ids AND i.taller.id = :tallerId")
    List<Long> idsArticulosVendidos(@Param("ids") Collection<Long> ids, @Param("tallerId") Long tallerId);

    /** Active sales in [desde, hasta). The cost only covers the products that have one. */
    @Query("""
            SELECT COUNT(DISTINCT v.id) AS ventas,
                   COALESCE(SUM(i.precio * i.cantidad), 0) AS total,
                   COALESCE(SUM(i.costo * i.cantidad), 0) AS costo,
                   SUM(CASE WHEN i.costo IS NOT NULL THEN i.precio * i.cantidad END) AS totalConCosto,
                   COUNT(i.id) - COUNT(i.costo) AS sinCosto
            FROM VentaItem i JOIN i.venta v
            WHERE v.taller.id = :tallerId AND v.anuladaAt IS NULL
              AND v.createdAt >= :desde AND v.createdAt < :hasta
            """)
    Resumen resumir(@Param("tallerId") Long tallerId,
                    @Param("desde") LocalDateTime desde, @Param("hasta") LocalDateTime hasta);

    interface Resumen {
        long getVentas();

        BigDecimal getTotal();

        BigDecimal getCosto();

        /** null when no product sold has a cost. */
        BigDecimal getTotalConCosto();

        long getSinCosto();
    }

    /** The lines of a page of sales in one query. */
    @Query("SELECT i FROM VentaItem i WHERE i.venta.id IN :ventaIds ORDER BY i.venta.id, i.posicion")
    List<VentaItem> deVentas(@Param("ventaIds") Collection<Long> ventaIds);
}
