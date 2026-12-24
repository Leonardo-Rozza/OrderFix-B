package com.leonardorozza.mvgrreparacionesbackend.salidas.persistence;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.MetodoPago;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SalidaRepository extends JpaRepository<Salida, Long> {

    Optional<Salida> findByIdAndTallerId(Long id, Long tallerId);

    /** Includes voided ones: a retry must never register again. */
    Optional<Salida> findByTallerIdAndOperacionId(Long tallerId, UUID operacionId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Salida s WHERE s.id = :id AND s.taller.id = :tallerId")
    Optional<Salida> findByIdAndTallerIdForUpdate(@Param("id") Long id, @Param("tallerId") Long tallerId);

    /** Both days included, latest day first. {@code usuarioId} null lists everybody's. The pageable must be unsorted. */
    @Query("""
            SELECT s FROM Salida s
            WHERE s.taller.id = :tallerId AND s.fecha BETWEEN :desde AND :hasta
              AND (:usuarioId IS NULL OR s.registradaPor.id = :usuarioId)
              AND s.categoria IN :categorias
            ORDER BY s.fecha DESC, s.id DESC
            """)
    Page<Salida> listar(@Param("tallerId") Long tallerId, @Param("usuarioId") Long usuarioId,
                        @Param("categorias") List<CategoriaSalida> categorias,
                        @Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta, Pageable pageable);

    List<Salida> findAllByTallerIdOrderByFechaAscIdAsc(Long tallerId);

    List<Salida> findAllByTallerIdAndFechaGreaterThanEqualAndFechaLessThanOrderByFechaAscIdAsc(
            Long tallerId, LocalDate desde, LocalDate hasta);

    /** Without the voided ones. Both days included. */
    @Query("""
            SELECT s.categoria AS categoria, s.metodo AS metodo, SUM(s.monto) AS total, COUNT(s) AS cantidad
            FROM Salida s
            WHERE s.taller.id = :tallerId AND s.anuladaAt IS NULL AND s.fecha BETWEEN :desde AND :hasta
            GROUP BY s.categoria, s.metodo
            """)
    List<Grupo> sumar(@Param("tallerId") Long tallerId, @Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);

    interface Grupo {
        CategoriaSalida getCategoria();
        MetodoPago getMetodo();
        BigDecimal getTotal();
        long getCantidad();
    }
}
