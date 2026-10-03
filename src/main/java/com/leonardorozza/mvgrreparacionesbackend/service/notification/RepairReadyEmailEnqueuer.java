package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Reparacion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoReparacion;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;

/** Captures metadata only; never resolves a transport or sends an email. */
@Service
public class RepairReadyEmailEnqueuer {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final boolean enabled;

    public RepairReadyEmailEnqueuer(JdbcTemplate jdbc, Clock clock,
            @Value("${ordenfix.reparaciones.email.enabled:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.enabled = enabled;
    }

    /** Join the repair transaction: capture and completion must commit or roll back together. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void capture(Reparacion repair, EstadoReparacion previous) {
        if (!enabled || previous == EstadoReparacion.COMPLETADO
                || repair.getEstado() != EstadoReparacion.COMPLETADO) {
            return;
        }

        var equipment = repair.getEquipo();
        var customer = equipment.getCliente();
        Long workshopId = repair.getTaller().getId();
        if (repair.getId() == null || workshopId == null
                || !Objects.equals(workshopId, equipment.getTaller().getId())
                || !Objects.equals(workshopId, customer.getTaller().getId())) {
            throw new IllegalStateException("Repair email event identity mismatch");
        }
        String state = customer.getEmail() == null || customer.getEmail().isBlank()
                ? "SIN_EMAIL" : "PENDIENTE";
        jdbc.update("""
                INSERT INTO public.reparacion_email_eventos
                    (id, taller_id, reparacion_id, evento, estado, created_at)
                VALUES (?, ?, ?, 'COMPLETADO', ?, ?)
                ON CONFLICT (taller_id, reparacion_id, evento) DO NOTHING
                """, UUID.randomUUID(), workshopId, repair.getId(), state, Timestamp.from(clock.instant()));
    }
}
