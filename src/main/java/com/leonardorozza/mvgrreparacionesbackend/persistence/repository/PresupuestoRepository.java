package com.leonardorozza.mvgrreparacionesbackend.persistence.repository;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Presupuesto;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface PresupuestoRepository extends JpaRepository<Presupuesto, Long> {

    /** Same order as findFirstByReparacionIdOrderByCreatedAtDescIdDesc: the first row is the answerable one. */
    List<Presupuesto> findByReparacionIdAndTallerIdOrderByCreatedAtDescIdDesc(Long reparacionId, Long tallerId);

    Optional<Presupuesto> findByIdAndReparacionIdAndTallerId(Long id, Long reparacionId, Long tallerId);

    Optional<Presupuesto> findFirstByReparacionIdOrderByCreatedAtDescIdDesc(Long reparacionId);

    @EntityGraph(attributePaths = "reparacion")
    List<Presupuesto> findAllByTallerIdOrderByIdAsc(Long tallerId);

    /** Export: presupuestos created in [desde, hasta) (storage-zone timestamps). */
    @EntityGraph(attributePaths = "reparacion")
    List<Presupuesto> findAllByTallerIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByIdAsc(
            Long tallerId, LocalDateTime desde, LocalDateTime hasta);

    boolean existsByReparacionIdAndTallerId(Long reparacionId, Long tallerId);

    /** IDs (de los pedidos) que tienen al menos un presupuesto: una sola query para listados. */
    @Query("SELECT DISTINCT p.reparacion.id FROM Presupuesto p WHERE p.reparacion.id IN :ids AND p.taller.id = :tallerId")
    List<Long> idsReparacionConPresupuestos(@Param("ids") List<Long> ids, @Param("tallerId") Long tallerId);
}
