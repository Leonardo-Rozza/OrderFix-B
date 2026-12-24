package com.leonardorozza.mvgrreparacionesbackend.ventas.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

public interface VentaRepository extends JpaRepository<Venta, Long> {

    Optional<Venta> findByIdAndTallerId(Long id, Long tallerId);

    /** Includes voided sales: a retry must never sell again. */
    Optional<Venta> findByTallerIdAndOperacionId(Long tallerId, UUID operacionId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Venta v WHERE v.id = :id AND v.taller.id = :tallerId")
    Optional<Venta> findByIdAndTallerIdForUpdate(@Param("id") Long id, @Param("tallerId") Long tallerId);

    /** Call it holding the workshop lock. */
    @Query("SELECT COALESCE(MAX(v.numero), 0) FROM Venta v WHERE v.taller.id = :tallerId")
    int ultimoNumero(@Param("tallerId") Long tallerId);

    /** Sales in [desde, hasta), newest first; {@code vendedorId} null lists everybody's. The pageable must be unsorted. */
    @Query("""
            SELECT v FROM Venta v
            WHERE v.taller.id = :tallerId AND v.createdAt >= :desde AND v.createdAt < :hasta
              AND (:vendedorId IS NULL OR v.vendedor.id = :vendedorId)
            ORDER BY v.createdAt DESC, v.id DESC
            """)
    Page<Venta> listar(@Param("tallerId") Long tallerId, @Param("vendedorId") Long vendedorId,
                       @Param("desde") LocalDateTime desde, @Param("hasta") LocalDateTime hasta, Pageable pageable);
}
