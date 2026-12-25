package com.leonardorozza.mvgrreparacionesbackend.persistence.repository;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

@Repository
public interface TallerRepository extends JpaRepository<Taller, Long> {

    /**
     * Toma el taller con lock de escritura: serializa la generación del número de
     * orden correlativo por taller (evita que dos ingresos simultáneos repitan el número).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Taller t WHERE t.id = :id")
    Optional<Taller> findByIdForUpdate(@Param("id") Long id);

    /**
     * For whoever registers or voids a cash movement: a cash closing waits for it, and it waits for a closing in progress.
     * Two of these never wait for each other. Take it after the row locks of the movement and before reading the clock.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT t FROM Taller t WHERE t.id = :id")
    Optional<Taller> findByIdForShare(@Param("id") Long id);

    /** Workshop switch: employees may see today's caja. */
    @Query("SELECT t.empleadosVenCajaDelDia FROM Taller t WHERE t.id = :id")
    Optional<Boolean> findEmpleadosVenCajaDelDiaById(@Param("id") Long id);

    /** The pricing settings, without loading the whole workshop. */
    @Query("""
            SELECT t.dolarPropio AS dolarPropio, t.dolarPropioFecha AS dolarPropioFecha, t.recargo AS recargo
            FROM Taller t WHERE t.id = :id
            """)
    Optional<AjustesPrecios> findAjustesPreciosById(@Param("id") Long id);

    interface AjustesPrecios {
        BigDecimal getDolarPropio();

        LocalDate getDolarPropioFecha();

        BigDecimal getRecargo();
    }
}
