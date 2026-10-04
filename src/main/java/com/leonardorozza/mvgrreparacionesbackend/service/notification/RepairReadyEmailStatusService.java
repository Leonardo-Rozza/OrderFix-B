package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.reparacion.RepairReadyEmailStatusDTO;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Tenant-scoped metadata only. Status and retry never resolve a transport or send mail. */
@Service
public final class RepairReadyEmailStatusService {
    private static final String REPAIR = "SELECT id FROM public.reparaciones WHERE id=? AND taller_id=?";
    private static final String CURRENT = """
            SELECT ev.id AS event_id,ev.estado AS event_state,ev.attempt_count,ev.available_at,
                   r.estado AS repair_state,eq.id AS equipment_id,c.id AS customer_id,c.email,
                   t.activo AS workshop_active,t.cierre_estado AS closure_state
              FROM public.reparaciones r
              LEFT JOIN public.reparacion_email_eventos ev
                ON ev.reparacion_id=r.id AND ev.taller_id=r.taller_id AND ev.evento='COMPLETADO'
              LEFT JOIN public.equipos eq ON eq.id=r.equipo_id AND eq.taller_id=r.taller_id
              LEFT JOIN public.clientes c ON c.id=eq.cliente_id AND c.taller_id=r.taller_id
              LEFT JOIN public.talleres t ON t.id=r.taller_id
             WHERE r.id=? AND r.taller_id=?
            """;
    private final JdbcTemplate jdbc;
    private final TenantService tenant;
    private final TransactionTemplate readTransaction;
    private final TransactionTemplate writeTransaction;
    private final boolean captureEnabled;
    private final boolean mailEnabled;
    private final boolean deliveryEnabled;
    private final String quarantine;

    public RepairReadyEmailStatusService(JdbcTemplate jdbc, PlatformTransactionManager manager, TenantService tenant,
            @Value("${ordenfix.reparaciones.email.enabled:false}") boolean captureEnabled,
            @Value("${mail.enabled:false}") boolean mailEnabled,
            @Value("${ordenfix.reparaciones.email.delivery-enabled:false}") boolean deliveryEnabled,
            @Value("${ordenfix.recovery.quarantine:false}") String quarantine) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.tenant = Objects.requireNonNull(tenant);
        readTransaction = transaction(manager, true);
        writeTransaction = transaction(manager, false);
        this.captureEnabled = captureEnabled;
        this.mailEnabled = mailEnabled;
        this.deliveryEnabled = deliveryEnabled;
        this.quarantine = quarantine;
    }

    public RepairReadyEmailStatusDTO getStatus(Long repairId) {
        return readTransaction.execute(status -> {
            long workshopId = tenant.currentTallerId();
            requireRepair(repairId, workshopId, false);
            Instant now = databaseTime();
            return describe(current(repairId, workshopId), now);
        });
    }

    public RepairReadyEmailStatusDTO retry(Long repairId) {
        return writeTransaction.execute(status -> {
            long workshopId = tenant.currentTallerId();
            // Admission precedes every row lock; repair-first matches repair update/delete ordering.
            requireRepair(repairId, workshopId, true);
            jdbc.queryForList("""
                    SELECT id FROM public.reparacion_email_eventos
                     WHERE taller_id=? AND reparacion_id=? AND evento='COMPLETADO' FOR UPDATE
                    """, UUID.class, workshopId, repairId);
            // READ COMMITTED re-reads after both lock waits, with authoritative fresh database time.
            Instant now = databaseTime();
            Snapshot current = current(repairId, workshopId);
            if (!retryable(current, now)) return describe(current, now);
            int changed = jdbc.update("""
                    UPDATE public.reparacion_email_eventos SET estado='PENDIENTE',updated_at=?
                     WHERE id=? AND taller_id=? AND reparacion_id=?
                       AND estado IN ('SIN_EMAIL','FALLO_PREVIO') AND attempt_count<10
                    """, Timestamp.from(now), current.id(), workshopId, repairId);
            // Neither attempts nor availability/backoff is reset. A repeated request is a no-op.
            return changed == 1 ? new RepairReadyEmailStatusDTO("PENDIENTE", false)
                    : describe(current(repairId, workshopId), now);
        });
    }

    private void requireRepair(Long repairId, long workshopId, boolean lock) {
        var rows = jdbc.queryForList(REPAIR + (lock ? " FOR UPDATE" : ""), Long.class, repairId, workshopId);
        if (rows.size() != 1) throw notFound();
    }

    private Snapshot current(Long repairId, long workshopId) {
        // Keep event truth even when the current repair is delivered or relations no longer qualify.
        var rows = jdbc.query(CURRENT, (rs, row) -> {
            Timestamp available = rs.getTimestamp("available_at");
            boolean coherent = "COMPLETADO".equals(rs.getString("repair_state"))
                    && rs.getObject("equipment_id") != null && rs.getObject("customer_id") != null
                    && rs.getBoolean("workshop_active") && "ABIERTO".equals(rs.getString("closure_state"));
            return new Snapshot(rs.getObject("event_id", UUID.class), rs.getString("event_state"),
                    rs.getInt("attempt_count"), available == null ? null : available.toInstant(),
                    coherent, validEmail(rs.getString("email")));
        }, repairId, workshopId);
        if (rows.size() != 1) throw notFound();
        return rows.getFirst();
    }

    private Instant databaseTime() {
        return Objects.requireNonNull(jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class)).toInstant();
    }

    private RepairReadyEmailStatusDTO describe(Snapshot snapshot, Instant now) {
        if (snapshot.id() == null)
            return new RepairReadyEmailStatusDTO(enabled() ? "NO_EVENTO" : "DESHABILITADO", false);
        return new RepairReadyEmailStatusDTO(snapshot.state(), retryable(snapshot, now));
    }

    private boolean retryable(Snapshot snapshot, Instant now) {
        if (!enabled() || snapshot.id() == null || !snapshot.coherent() || !snapshot.validEmail()
                || snapshot.attempts() >= 10) return false;
        return "SIN_EMAIL".equals(snapshot.state()) || ("FALLO_PREVIO".equals(snapshot.state())
                && snapshot.available() != null && !snapshot.available().isAfter(now));
    }

    private boolean enabled() {
        return captureEnabled && mailEnabled && deliveryEnabled && "false".equals(quarantine);
    }

    private static boolean validEmail(String value) {
        if (value == null || value.isBlank() || value.chars().anyMatch(Character::isISOControl)) return false;
        try {
            var addresses = InternetAddress.parse(value, true);
            if (addresses.length != 1 || addresses[0].isGroup() || addresses[0].getPersonal() != null
                    || !value.equals(addresses[0].getAddress())) return false;
            addresses[0].validate();
            return true;
        } catch (Exception invalidAddress) {
            // Validation is local; never expose or retain recipient/provider diagnostics.
            return false;
        }
    }

    private static TransactionTemplate transaction(PlatformTransactionManager manager, boolean readOnly) {
        var transaction = new TransactionTemplate(Objects.requireNonNull(manager));
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.setTimeout(5);
        transaction.setReadOnly(readOnly);
        return transaction;
    }

    private static ResourceNotFoundException notFound() {
        return new ResourceNotFoundException("Reparación no encontrada.");
    }

    private record Snapshot(UUID id, String state, int attempts, Instant available,
                            boolean coherent, boolean validEmail) {
        @Override public String toString() { return "RepairReadyEmailStatus[redacted]"; }
    }
}
