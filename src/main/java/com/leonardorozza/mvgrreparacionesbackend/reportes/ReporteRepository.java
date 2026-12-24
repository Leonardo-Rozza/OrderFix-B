package com.leonardorozza.mvgrreparacionesbackend.reportes;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoMovimientoStock;
import com.leonardorozza.mvgrreparacionesbackend.ventas.persistence.Venta;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/** Read-only queries of the reports. They bring flat rows; the sums are done in Java, where they are tested. */
public interface ReporteRepository extends Repository<Venta, Long> {

    /** A product of a sale that was not voided. A loose item has no article: its name is the one that was typed. */
    record Linea(Long ventaId, LocalDateTime fecha, Long articuloId, String nombre, String categoria, Integer stock,
                 int cantidad, BigDecimal precio, BigDecimal costo) {
    }

    @Query("""
            SELECT new com.leonardorozza.mvgrreparacionesbackend.reportes.ReporteRepository$Linea(
                v.id, v.createdAt, a.id, COALESCE(a.nombre, i.nombre), a.categoria, a.stock, i.cantidad, i.precio, i.costo)
            FROM VentaItem i JOIN i.venta v LEFT JOIN i.articulo a
            WHERE v.taller.id = :tallerId AND v.anuladaAt IS NULL
              AND v.createdAt >= :desde AND v.createdAt < :hasta
            ORDER BY v.id, i.posicion
            """)
    List<Linea> lineasVendidas(@Param("tallerId") Long tallerId,
                               @Param("desde") LocalDateTime desde, @Param("hasta") LocalDateTime hasta);

    record Uso(Long articuloId, String nombre, String categoria, int stock, long delta) {
    }

    /** Net change per article; negative means units that left. */
    @Query("""
            SELECT new com.leonardorozza.mvgrreparacionesbackend.reportes.ReporteRepository$Uso(
                a.id, a.nombre, a.categoria, a.stock, SUM(m.delta))
            FROM MovimientoStock m JOIN m.articulo a
            WHERE m.taller.id = :tallerId AND m.tipo IN :tipos AND m.createdAt >= :desde AND m.createdAt < :hasta
            GROUP BY a.id, a.nombre, a.categoria, a.stock
            """)
    List<Uso> uso(@Param("tallerId") Long tallerId, @Param("tipos") Collection<TipoMovimientoStock> tipos,
                  @Param("desde") LocalDateTime desde, @Param("hasta") LocalDateTime hasta);

    record ArticuloActivo(Long id, String nombre, String categoria, int stock, int stockMinimo, BigDecimal costo,
                          BigDecimal costoUsd, LocalDateTime creado) {
    }

    @Query("""
            SELECT new com.leonardorozza.mvgrreparacionesbackend.reportes.ReporteRepository$ArticuloActivo(
                a.id, a.nombre, a.categoria, a.stock, a.stockMinimo, a.costo, a.costoUsd, a.createdAt)
            FROM Articulo a WHERE a.taller.id = :tallerId AND a.activo = true
            """)
    List<ArticuloActivo> articulosActivos(@Param("tallerId") Long tallerId);

    @Query("""
            SELECT new com.leonardorozza.mvgrreparacionesbackend.reportes.MovimientoReporte(
                m.articulo.id, m.tipo, m.delta, m.stockResultante, m.createdAt)
            FROM MovimientoStock m
            WHERE m.taller.id = :tallerId AND m.createdAt >= :desde
            ORDER BY m.createdAt, m.id
            """)
    List<MovimientoReporte> movimientosDesde(@Param("tallerId") Long tallerId, @Param("desde") LocalDateTime desde);

    /** Start of the sales history; null when the workshop never sold. A voided sale is a mistake or a test, not a start. */
    @Query("SELECT MIN(v.createdAt) FROM Venta v WHERE v.taller.id = :tallerId AND v.anuladaAt IS NULL")
    LocalDateTime primeraVenta(@Param("tallerId") Long tallerId);
}
