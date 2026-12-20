package com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface ReparacionAvisoRepository extends JpaRepository<ReparacionAviso, Long> {

    Optional<ReparacionAviso> findByIdAndReparacionIdAndTallerId(Long id, Long reparacionId, Long tallerId);

    /** The newest notice written in {@code estado} since the order entered it (the one the list looks at). */
    Optional<ReparacionAviso> findFirstByReparacionIdAndTallerIdAndEstadoAndCreatedAtGreaterThanEqualOrderByCreatedAtDescIdDesc(
            Long reparacionId, Long tallerId, EstadoReparacion estado, LocalDateTime desde);
}
