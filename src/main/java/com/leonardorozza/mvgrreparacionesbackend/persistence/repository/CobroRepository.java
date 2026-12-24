package com.leonardorozza.mvgrreparacionesbackend.persistence.repository;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Cobro;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CobroRepository extends JpaRepository<Cobro, Long> {

    /** Includes annulled movements: retrying must never recreate them. */
    Optional<Cobro> findByTallerIdAndReparacionIdAndOperacionId(
            Long tallerId, Long reparacionId, UUID operacionId);

    @EntityGraph(attributePaths = "anuladoPor")
    List<Cobro> findByReparacionIdAndTallerIdOrderByCreatedAtDesc(Long reparacionId, Long tallerId);

    List<Cobro> findByReparacionIdAndTallerIdAndAnuladoAtIsNullOrderByCreatedAtAscIdAsc(
            Long reparacionId, Long tallerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT c FROM Cobro c
            WHERE c.id = :id
              AND c.reparacion.id = :reparacionId
              AND c.taller.id = :tallerId
            """)
    Optional<Cobro> findByIdAndReparacionIdAndTallerIdForUpdate(
            @Param("id") Long id,
            @Param("reparacionId") Long reparacionId,
            @Param("tallerId") Long tallerId);

    /** Incluye activos y anulados: cualquier movimiento histórico impide la baja física. */
    boolean existsByReparacionId(Long reparacionId);

    /** IDs (de los pedidos) con algún cobro, anulado o no: una sola query para listados. */
    @Query("SELECT DISTINCT c.reparacion.id FROM Cobro c WHERE c.reparacion.id IN :ids AND c.taller.id = :tallerId")
    List<Long> idsReparacionConCobros(@Param("ids") List<Long> ids, @Param("tallerId") Long tallerId);

    @Query("""
            SELECT COALESCE(SUM(c.monto), 0)
            FROM Cobro c
            WHERE c.reparacion.id = :reparacionId
              AND c.anuladoAt IS NULL
            """)
    BigDecimal sumByReparacionId(@Param("reparacionId") Long reparacionId);

    /** Cobrado agrupado por reparación (para enriquecer listados sin N+1). */
    @Query("""
            SELECT c.reparacion.id, COALESCE(SUM(c.monto), 0)
            FROM Cobro c
            WHERE c.reparacion.id IN :ids
              AND c.anuladoAt IS NULL
            GROUP BY c.reparacion.id
            """)
    List<Object[]> sumByReparacionIds(@Param("ids") List<Long> ids);

    List<Cobro> findByVentaIdInOrderByIdAsc(Collection<Long> ventaIds);

    @EntityGraph(attributePaths = "venta")
    List<Cobro> findByTallerIdAndAnuladoAtIsNullAndCreatedAtBetween(
            Long tallerId, LocalDateTime desde, LocalDateTime hasta);

    /** Active cash taken in [desde, hasta) (storage-zone timestamps); 0 when none. */
    @Query("""
            SELECT COALESCE(SUM(c.monto), 0) FROM Cobro c
            WHERE c.taller.id = :tallerId AND c.anuladoAt IS NULL
              AND c.createdAt >= :desde AND c.createdAt < :hasta
            """)
    BigDecimal sumActivosEntre(@Param("tallerId") Long tallerId,
                               @Param("desde") LocalDateTime desde,
                               @Param("hasta") LocalDateTime hasta);

    @EntityGraph(attributePaths = {"reparacion", "venta", "anuladoPor"})
    List<Cobro> findAllByTallerIdOrderByIdAsc(Long tallerId);

    /** Export: cobros taken in [desde, hasta) (storage-zone timestamps), annulled included. */
    @EntityGraph(attributePaths = {"reparacion", "venta", "anuladoPor"})
    List<Cobro> findAllByTallerIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByIdAsc(
            Long tallerId, LocalDateTime desde, LocalDateTime hasta);
}
