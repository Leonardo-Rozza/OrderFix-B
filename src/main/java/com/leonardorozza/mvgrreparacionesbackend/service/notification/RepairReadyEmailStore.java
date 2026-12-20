package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureGate;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureBlockedException;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureBusyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/** Durable metadata only. Every returned claim/permit has completed its own transaction. */
@Service
public final class RepairReadyEmailStore {
    private static final String CURRENT_RELATIONS = """
             FROM public.reparacion_email_eventos ev
             JOIN public.reparaciones r ON r.id=ev.reparacion_id AND r.taller_id=ev.taller_id
             JOIN public.equipos eq ON eq.id=r.equipo_id AND eq.taller_id=ev.taller_id
             JOIN public.clientes c ON c.id=eq.cliente_id AND c.taller_id=ev.taller_id
             JOIN public.talleres t ON t.id=ev.taller_id
            """;
    private static final String OPERATIONAL = " AND r.estado='COMPLETADO' AND t.activo AND t.cierre_estado='ABIERTO'";
    private final JdbcTemplate jdbc;
    private final WorkshopClosureGate gate;
    private final TransactionTemplate transaction;

    public RepairReadyEmailStore(JdbcTemplate jdbc, PlatformTransactionManager manager, WorkshopClosureGate gate) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.gate = Objects.requireNonNull(gate);
        transaction = new TransactionTemplate(Objects.requireNonNull(manager));
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.setTimeout(5);
    }

    /** Recovery is a separate bounded transaction, so expiry row locks cannot precede admission. */
    void recoverExpired() {
        transaction.executeWithoutResult(status -> jdbc.update("""
                WITH expired AS MATERIALIZED (
                    SELECT id FROM public.reparacion_email_eventos
                     WHERE estado='EN_CURSO' AND lease_until<=clock_timestamp()
                     ORDER BY lease_until,id LIMIT 20 FOR UPDATE SKIP LOCKED)
                UPDATE public.reparacion_email_eventos ev
                   SET estado='INCIERTO',lease_token=NULL,lease_until=NULL,updated_at=clock_timestamp()
                  FROM expired
                 WHERE ev.id=expired.id AND ev.estado='EN_CURSO' AND ev.lease_until<=clock_timestamp()
                """));
    }

    Claim claimNext() {
        return transaction.execute(status -> {
            var candidates = jdbc.query("SELECT ev.id,ev.taller_id,ev.reparacion_id,ev.attempt_count" + CURRENT_RELATIONS
                            + " WHERE ev.estado IN ('PENDIENTE','FALLO_PREVIO') AND ev.attempt_count<10"
                            + " AND ev.available_at<=clock_timestamp()" + OPERATIONAL
                            + " ORDER BY ev.available_at,ev.created_at,ev.id LIMIT 20",
                    (rs, row) -> new Claim(rs.getObject(1, UUID.class), rs.getLong(2), rs.getLong(3),
                            UUID.randomUUID(), rs.getInt(4) + 1));
            for (Claim candidate : candidates) {
                try { gate.requireOperational(candidate.workshopId()); }
                catch (WorkshopClosureBlockedException | WorkshopClosureBusyException unavailable) { continue; }
                // Admission always precedes an event row lock. Skip a busy first row rather than waiting.
                var locked = jdbc.queryForList("""
                        SELECT attempt_count FROM public.reparacion_email_eventos
                         WHERE id=? AND taller_id=? AND reparacion_id=?
                           AND estado IN ('PENDIENTE','FALLO_PREVIO') AND attempt_count<10
                           AND available_at<=clock_timestamp() FOR UPDATE SKIP LOCKED
                        """, Integer.class, candidate.id(), candidate.workshopId(), candidate.repairId());
                if (locked.isEmpty() || !coherent(candidate)) continue;
                Claim claim = new Claim(candidate.id(), candidate.workshopId(), candidate.repairId(),
                        candidate.token(), locked.getFirst() + 1);
                // The timestamp is evaluated after every lock/admission wait, once for both lease fields.
                jdbc.update("""
                        WITH stamp AS MATERIALIZED (SELECT clock_timestamp() AS now)
                        UPDATE public.reparacion_email_eventos ev
                           SET estado='EN_CURSO',attempt_count=attempt_count+1,lease_token=?,
                               lease_until=stamp.now+INTERVAL '120 seconds',updated_at=stamp.now
                          FROM stamp WHERE ev.id=?
                        """, claim.token(), claim.id());
                return claim;
            }
            return null;
        });
    }

    private boolean coherent(Claim claim) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1" + CURRENT_RELATIONS
                        + " WHERE ev.id=? AND ev.taller_id=? AND ev.reparacion_id=?" + OPERATIONAL + ")",
                Boolean.class, claim.id(), claim.workshopId(), claim.repairId()));
    }

    RepairReadyEmailTransport.Request target(Claim claim) {
        return transaction.execute(status -> {
            gate.requireOperational(claim.workshopId());
            return currentTarget(claim);
        });
    }

    boolean permits(Claim claim, RepairReadyEmailTransport.Request prepared) {
        if (prepared == null || TransactionSynchronizationManager.isActualTransactionActive()) return false;
        // Failure or unknown commit propagates to the adapter's known-before-send refusal path.
        return Boolean.TRUE.equals(transaction.execute(status -> {
            gate.requireOperational(claim.workshopId());
            var current = currentTarget(claim);
            return current != null && Objects.equals(current.recipient(), prepared.recipient())
                    && Objects.equals(current.trackingCode(), prepared.trackingCode());
        }));
    }

    private RepairReadyEmailTransport.Request currentTarget(Claim claim) {
        // No address or bearer code appears in bind parameters, persisted metadata or representations.
        var rows = jdbc.query("SELECT c.email,r.codigo_seguimiento" + CURRENT_RELATIONS
                        + " WHERE ev.id=? AND ev.taller_id=? AND ev.reparacion_id=?"
                        + " AND ev.estado='EN_CURSO' AND ev.lease_token=? AND ev.lease_until>clock_timestamp()"
                        + OPERATIONAL,
                (rs, row) -> new RepairReadyEmailTransport.Request(rs.getString(1), rs.getString(2)),
                claim.id(), claim.workshopId(), claim.repairId(), claim.token());
        return rows.size() == 1 ? rows.getFirst() : null;
    }

    void acknowledge(Claim claim, Outcome outcome) {
        transaction.executeWithoutResult(status -> {
            // Do not put a time predicate on the locking SELECT: evaluate the deadline after waiting.
            var locked = jdbc.queryForList("""
                    SELECT id FROM public.reparacion_email_eventos
                     WHERE id=? AND taller_id=? AND reparacion_id=? AND estado='EN_CURSO' AND lease_token=? FOR UPDATE
                    """, UUID.class, claim.id(), claim.workshopId(), claim.repairId(), claim.token());
            if (locked.isEmpty()) return;
            String state = switch (outcome) {
                case ACCEPTED -> "ACEPTADO";
                case PRE_SEND_FAILURE -> "FALLO_PREVIO";
                case MISSING_EMAIL -> "SIN_EMAIL";
                case UNCERTAIN -> "INCIERTO";
            };
            long delay = Math.min(3600, 30L << Math.min(Math.max(claim.attempt() - 1, 0), 7));
            int updated = jdbc.update("""
                    WITH stamp AS MATERIALIZED (SELECT clock_timestamp() AS now)
                    UPDATE public.reparacion_email_eventos ev
                       SET estado=?,lease_token=NULL,lease_until=NULL,updated_at=stamp.now,
                           accepted_at=CASE WHEN ?='ACEPTADO' THEN stamp.now ELSE NULL END,
                           available_at=CASE WHEN ?='FALLO_PREVIO' THEN stamp.now+make_interval(secs=>?) ELSE ev.available_at END
                      FROM stamp
                     WHERE ev.id=? AND ev.taller_id=? AND ev.reparacion_id=?
                       AND ev.estado='EN_CURSO' AND ev.lease_token=? AND ev.lease_until>stamp.now
                    """, state, state, state, delay, claim.id(), claim.workshopId(), claim.repairId(), claim.token());
            if (updated == 1 && outcome == Outcome.ACCEPTED) recordNotice(claim);
        });
    }

    /**
     * An accepted ready email counts as a customer notice, so nobody is told twice. Same transaction as the
     * acceptance, written at most once (the partial unique index) and only while the order is still COMPLETADO.
     * It must never make the acceptance wait or fail: the order row is locked with SKIP LOCKED, so an employee
     * editing the order at this very moment simply decides what the customer was told (a state change moves
     * estado_desde past this notice anyway). created_at is the local time the application writes everywhere
     * else, so it compares with reparaciones.estado_desde.
     */
    private void recordNotice(Claim claim) {
        jdbc.update("""
                WITH locked AS MATERIALIZED (
                    SELECT r.id, r.taller_id FROM public.reparaciones r
                     WHERE r.id=? AND r.taller_id=? AND r.estado='COMPLETADO'
                       FOR KEY SHARE OF r SKIP LOCKED)
                INSERT INTO public.reparacion_avisos (taller_id, reparacion_id, estado, canal, created_at)
                SELECT taller_id, id, 'COMPLETADO', 'EMAIL', ? FROM locked
                ON CONFLICT DO NOTHING
                """, claim.repairId(), claim.workshopId(), Timestamp.valueOf(LocalDateTime.now()));
    }

    enum Outcome { ACCEPTED, PRE_SEND_FAILURE, MISSING_EMAIL, UNCERTAIN }
    record Claim(UUID id, long workshopId, long repairId, UUID token, int attempt) {
        @Override public String toString() { return "RepairReadyEmailClaim[redacted]"; }
    }
}
