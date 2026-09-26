package com.leonardorozza.mvgrreparacionesbackend.persistence.repository;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Presupuesto;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PresupuestoRepository extends JpaRepository<Presupuesto, Long> {

    List<Presupuesto> findByReparacionIdAndTallerIdOrderByCreatedAtDesc(Long reparacionId, Long tallerId);

    Optional<Presupuesto> findByIdAndReparacionIdAndTallerId(Long id, Long reparacionId, Long tallerId);

    Optional<Presupuesto> findFirstByReparacionIdOrderByCreatedAtDescIdDesc(Long reparacionId);

    List<Presupuesto> findAllByTallerIdOrderByIdAsc(Long tallerId);
}
