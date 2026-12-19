package com.leonardorozza.mvgrreparacionesbackend.persistence.repository;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.CotizacionDolar;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Optional;

@Repository
public interface CotizacionDolarRepository extends JpaRepository<CotizacionDolar, LocalDate> {

    /** The last published day. */
    Optional<CotizacionDolar> findFirstByOrderByFechaDesc();
}
