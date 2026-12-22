package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureBlockedException;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureBusyException;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureGate;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.email.SubscriptionEmailTemplate;
import com.leonardorozza.mvgrreparacionesbackend.service.email.SubscriptionEmailType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Durable metadata only, with the states and lease of the repair outbox. Each call owns its transaction. */
@Service
public class SubscriptionEmailStore {
    private static final String OPERATIONAL = "(t.activo AND t.cierre_estado='ABIERTO')";
    private static final String PENDING = "ev.estado IN ('PENDIENTE','FALLO_PREVIO') AND ev.attempt_count<10";
    private static final String FROM = " FROM public.suscripcion_email_eventos ev"
            + " JOIN public.talleres t ON t.id=ev.taller_id ";

    private final JdbcTemplate jdbc;
    private final WorkshopClosureGate gate;
    private final SuscripcionRepository subscriptions;
    private final SubscriptionNoticeTruth truth;
    private final BusinessCalendar calendar;
    private final TransactionTemplate transaction;
    private final int freeLimit;

    public SubscriptionEmailStore(JdbcTemplate jdbc, PlatformTransactionManager manager, WorkshopClosureGate gate,
            SuscripcionRepository subscriptions, SubscriptionNoticeTruth truth, BusinessCalendar calendar,
            @Value("${plan.free.max-reparaciones-mes:25}") int freeLimit) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.gate = Objects.requireNonNull(gate);
        this.subscriptions = subscriptions;
        this.truth = truth;
        this.calendar = calendar;
        this.freeLimit = freeLimit;
        transaction = new TransactionTemplate(Objects.requireNonNull(manager));
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.setTimeout(5);
    }

    /** An expired lease may have been sent; a closed or closing workshop gets nothing. */
    void settle() {
        transaction.executeWithoutResult(status -> {
            jdbc.update("""
                    WITH expired AS MATERIALIZED (
                        SELECT id FROM public.suscripcion_email_eventos
                         WHERE estado='EN_CURSO' AND lease_until<=clock_timestamp()
                         ORDER BY lease_until,id LIMIT 20 FOR UPDATE SKIP LOCKED)
                    UPDATE public.suscripcion_email_eventos ev
                       SET estado='INCIERTO',lease_token=NULL,lease_until=NULL,updated_at=clock_timestamp()
                      FROM expired
                     WHERE ev.id=expired.id AND ev.estado='EN_CURSO' AND ev.lease_until<=clock_timestamp()
                    """);
            jdbc.update("WITH closed AS MATERIALIZED (SELECT ev.id" + FROM + "WHERE " + PENDING + " AND NOT "
                    + OPERATIONAL + " FOR UPDATE OF ev SKIP LOCKED)"
                    + " UPDATE public.suscripcion_email_eventos ev SET estado='DESCARTADO',updated_at=clock_timestamp()"
                    + " FROM closed WHERE ev.id=closed.id");
        });
    }

    Claim claimNext() {
        return transaction.execute(status -> {
            var candidates = jdbc.query("SELECT ev.id,ev.taller_id" + FROM + "WHERE " + PENDING
                            + " AND ev.available_at<=clock_timestamp() AND " + OPERATIONAL
                            + " ORDER BY ev.available_at,ev.created_at,ev.id LIMIT 20",
                    (rs, row) -> new Claim(rs.getObject(1, UUID.class), rs.getLong(2), UUID.randomUUID(), 0));
            for (Claim candidate : candidates) {
                try { gate.requireOperational(candidate.workshopId()); }
                catch (WorkshopClosureBlockedException | WorkshopClosureBusyException unavailable) { continue; }
                var locked = jdbc.queryForList("SELECT ev.attempt_count FROM public.suscripcion_email_eventos ev"
                                + " WHERE ev.id=? AND " + PENDING + " AND ev.available_at<=clock_timestamp()"
                                + " FOR UPDATE SKIP LOCKED", Integer.class, candidate.id());
                if (locked.isEmpty()) continue;
                jdbc.update("""
                        WITH stamp AS MATERIALIZED (SELECT clock_timestamp() AS now)
                        UPDATE public.suscripcion_email_eventos ev
                           SET estado='EN_CURSO',attempt_count=attempt_count+1,lease_token=?,
                               lease_until=stamp.now+INTERVAL '120 seconds',updated_at=stamp.now
                          FROM stamp WHERE ev.id=?
                        """, candidate.token(), candidate.id());
                return new Claim(candidate.id(), candidate.workshopId(), candidate.token(), locked.getFirst() + 1);
            }
            return null;
        });
    }

    /** What to do with a claimed event, decided on current data. */
    Target target(Claim claim) {
        return transaction.execute(status -> {
            gate.requireOperational(claim.workshopId());
            return currentTarget(claim);
        });
    }

    boolean permits(Claim claim, SubscriptionEmailTransport.Request prepared) {
        if (prepared == null || TransactionSynchronizationManager.isActualTransactionActive()) return false;
        return Boolean.TRUE.equals(transaction.execute(status -> {
            gate.requireOperational(claim.workshopId());
            var current = currentTarget(claim);
            return current != null && prepared.equals(current.request());
        }));
    }

    private Target currentTarget(Claim claim) {
        var rows = jdbc.query("SELECT ev.tipo,ev.clave,ev.monto,ev.moneda,ev.fecha_referencia,t.nombre" + FROM
                        + "WHERE ev.id=? AND ev.taller_id=? AND ev.estado='EN_CURSO' AND ev.lease_token=?"
                        + " AND ev.lease_until>clock_timestamp() AND " + OPERATIONAL,
                (rs, row) -> new Event(SubscriptionEmailType.valueOf(rs.getString(1)), rs.getString(2),
                        rs.getBigDecimal(3), rs.getString(4), instant(rs.getTimestamp(5)), rs.getString(6)),
                claim.id(), claim.workshopId(), claim.token());
        if (rows.size() != 1) return null;
        Event event = rows.getFirst();
        var subscription = subscriptions.findByTallerId(claim.workshopId()).orElse(null);
        if (subscription == null || !truth.stillTrue(event.type(), event.key(), subscription, event.date())) {
            return new Target(Decision.DISCARD, null);
        }
        var owners = jdbc.query("""
                SELECT email,email_verificado FROM public.users
                 WHERE taller_id=? AND role='ADMIN' AND active ORDER BY id LIMIT 1
                """, (rs, row) -> new Owner(rs.getString(1), rs.getBoolean(2)), claim.workshopId());
        if (owners.isEmpty() || owners.getFirst().email() == null || owners.getFirst().email().isBlank()
                || (event.type() == SubscriptionEmailType.PRUEBA_POR_TERMINAR && !owners.getFirst().verified())) {
            return new Target(Decision.NO_EMAIL, null);
        }
        var notice = new SubscriptionEmailTemplate.Notice(event.type(), event.workshop(), event.amount(),
                event.currency(), event.date() == null ? null : event.date().atZone(calendar.zone()).toLocalDate(),
                freeLimit);
        return new Target(Decision.SEND, new SubscriptionEmailTransport.Request(owners.getFirst().email(), notice));
    }

    void acknowledge(Claim claim, Outcome outcome) {
        transaction.executeWithoutResult(status -> {
            var locked = jdbc.queryForList("""
                    SELECT id FROM public.suscripcion_email_eventos
                     WHERE id=? AND estado='EN_CURSO' AND lease_token=? FOR UPDATE
                    """, UUID.class, claim.id(), claim.token());
            if (locked.isEmpty()) return;
            String state = switch (outcome) {
                case ACCEPTED -> "ACEPTADO";
                case PRE_SEND_FAILURE -> "FALLO_PREVIO";
                case MISSING_EMAIL -> "SIN_EMAIL";
                case UNCERTAIN -> "INCIERTO";
                case DISCARDED -> "DESCARTADO";
            };
            // From the 60 s recipient cooldown up to 6 h, so a full daily cap can be outlived.
            long delay = Math.min(21_600, 60L << Math.min(Math.max(claim.attempt() - 1, 0), 9));
            jdbc.update("""
                    WITH stamp AS MATERIALIZED (SELECT clock_timestamp() AS now)
                    UPDATE public.suscripcion_email_eventos ev
                       SET estado=?,lease_token=NULL,lease_until=NULL,updated_at=stamp.now,
                           accepted_at=CASE WHEN ?='ACEPTADO' THEN stamp.now ELSE NULL END,
                           available_at=CASE WHEN ?='FALLO_PREVIO' THEN stamp.now+make_interval(secs=>?) ELSE ev.available_at END
                      FROM stamp
                     WHERE ev.id=? AND ev.estado='EN_CURSO' AND ev.lease_token=? AND ev.lease_until>stamp.now
                    """, state, state, state, delay, claim.id(), claim.token());
        });
    }

    /** Time until the earliest retry or lease end; empty when nothing is pending. */
    Optional<Duration> nextDue() {
        return Optional.ofNullable(transaction.execute(status -> jdbc.queryForObject(
                "SELECT CEIL(EXTRACT(EPOCH FROM min(CASE WHEN ev.estado='EN_CURSO' THEN ev.lease_until"
                        + " ELSE ev.available_at END)-clock_timestamp())*1000)" + FROM
                        + "WHERE ev.estado='EN_CURSO' OR (" + PENDING + " AND " + OPERATIONAL + ")",
                BigDecimal.class))).map(millis -> Duration.ofMillis(Math.max(0, millis.longValue())));
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    enum Outcome { ACCEPTED, PRE_SEND_FAILURE, MISSING_EMAIL, UNCERTAIN, DISCARDED }
    enum Decision { SEND, DISCARD, NO_EMAIL }
    record Target(Decision decision, SubscriptionEmailTransport.Request request) { }
    record Claim(UUID id, long workshopId, UUID token, int attempt) {
        @Override public String toString() { return "SubscriptionEmailClaim[redacted]"; }
    }
    private record Event(SubscriptionEmailType type, String key, BigDecimal amount, String currency,
                         Instant date, String workshop) { }
    private record Owner(String email, boolean verified) { }
}
