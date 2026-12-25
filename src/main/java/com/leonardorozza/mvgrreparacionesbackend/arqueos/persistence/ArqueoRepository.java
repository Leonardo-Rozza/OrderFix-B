package com.leonardorozza.mvgrreparacionesbackend.arqueos.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/** The sums are cash only. A movement belongs to a period by when it was registered: after desde, up to hasta. */
public interface ArqueoRepository extends JpaRepository<Arqueo, Long> {

    Optional<Arqueo> findByIdAndTallerId(Long id, Long tallerId);

    /** Includes voided ones: a retry must never register again. */
    Optional<Arqueo> findByTallerIdAndOperacionId(Long tallerId, UUID operacionId);

    /** Where the current period starts. */
    Optional<Arqueo> findFirstByTallerIdAndAnuladoAtIsNullOrderByHastaDescIdDesc(Long tallerId);

    /** Newest first, voided ones included. {@code usuarioId} null lists everybody's. The pageable must be unsorted. */
    @Query("""
            SELECT a FROM Arqueo a
            WHERE a.taller.id = :tallerId AND a.hasta >= :desde
              AND (:usuarioId IS NULL OR a.registradoPor.id = :usuarioId)
            ORDER BY a.hasta DESC, a.id DESC
            """)
    Page<Arqueo> listar(@Param("tallerId") Long tallerId, @Param("usuarioId") Long usuarioId,
                        @Param("desde") LocalDateTime desde, Pageable pageable);

    @Query("""
            SELECT COALESCE(SUM(c.monto), 0) FROM Cobro c
            WHERE c.taller.id = :tallerId AND c.metodo = MetodoPago.EFECTIVO AND c.anuladoAt IS NULL
              AND c.createdAt > :desde AND c.createdAt <= :hasta
            """)
    BigDecimal cobros(@Param("tallerId") Long tallerId, @Param("desde") LocalDateTime desde, @Param("hasta") LocalDateTime hasta);

    @Query("""
            SELECT COALESCE(SUM(c.monto), 0) FROM Cobro c
            WHERE c.taller.id = :tallerId AND c.metodo = MetodoPago.EFECTIVO AND c.createdAt <= :desde
              AND c.anuladoAt > :desde AND c.anuladoAt <= :hasta
            """)
    BigDecimal cobrosDeAntesAnulados(
            @Param("tallerId") Long tallerId, @Param("desde") LocalDateTime desde, @Param("hasta") LocalDateTime hasta);

    /** {@code dia} is the first business day that counts. */
    @Query("""
            SELECT COALESCE(SUM(s.monto), 0) FROM Salida s
            WHERE s.taller.id = :tallerId AND s.metodo = MetodoPago.EFECTIVO AND s.anuladaAt IS NULL
              AND s.createdAt > :desde AND s.createdAt <= :hasta AND s.fecha >= :dia
            """)
    BigDecimal salidas(@Param("tallerId") Long tallerId, @Param("desde") LocalDateTime desde,
                       @Param("hasta") LocalDateTime hasta, @Param("dia") LocalDate dia);

    /** Registered in this period with a date before it: that cash was already missing in the previous count. */
    @Query("""
            SELECT COALESCE(SUM(s.monto), 0) FROM Salida s
            WHERE s.taller.id = :tallerId AND s.metodo = MetodoPago.EFECTIVO AND s.anuladaAt IS NULL
              AND s.createdAt > :desde AND s.createdAt <= :hasta AND s.fecha < :dia
            """)
    BigDecimal salidasDeAntes(@Param("tallerId") Long tallerId, @Param("desde") LocalDateTime desde,
                              @Param("hasta") LocalDateTime hasta, @Param("dia") LocalDate dia);

    @Query("""
            SELECT COALESCE(SUM(s.monto), 0) FROM Salida s
            WHERE s.taller.id = :tallerId AND s.metodo = MetodoPago.EFECTIVO AND s.createdAt <= :desde
              AND s.anuladaAt > :desde AND s.anuladaAt <= :hasta
            """)
    BigDecimal salidasDeAntesAnuladas(
            @Param("tallerId") Long tallerId, @Param("desde") LocalDateTime desde, @Param("hasta") LocalDateTime hasta);
}
