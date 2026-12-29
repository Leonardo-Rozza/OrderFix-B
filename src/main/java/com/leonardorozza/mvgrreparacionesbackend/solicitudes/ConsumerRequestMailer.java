package com.leonardorozza.mvgrreparacionesbackend.solicitudes;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryGuard;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryOutcome;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * At least once. Claiming an email already plans its next attempt, so a restart in the middle only delays it. Twelve attempts
 * cover about a day and a half, which outlives a spent daily limit.
 */
@Service
public class ConsumerRequestMailer {
    private static final Logger LOG = LoggerFactory.getLogger(ConsumerRequestMailer.class);
    static final int MAX_ATTEMPTS = 12;
    private static final String PENDING = "aceptado_at IS NULL AND intentos<" + MAX_ATTEMPTS;

    private final JdbcTemplate jdbc;
    private final EmailDeliveryGuard guard;
    private final EmailSender sender;
    private final BusinessCalendar calendar;
    private final String operatorEmail;

    public ConsumerRequestMailer(JdbcTemplate jdbc, EmailDeliveryGuard guard, EmailSender sender, BusinessCalendar calendar,
            @Value("${ordenfix.solicitudes.operator-email:contacto@orden-fix.com.ar}") String operatorEmail) {
        this.jdbc = jdbc;
        this.guard = guard;
        this.sender = sender;
        this.calendar = calendar;
        this.operatorEmail = operatorEmail;
    }

    /** True means one email was tried, not that it was accepted. Must run outside a transaction. */
    boolean sendNext() {
        // 2, 4, 8… minutes, up to 6 hours. The first step already outlives the cooldown of the operator's mailbox.
        var claims = jdbc.query("""
                UPDATE public.solicitud_consumidor_emails e
                   SET intentos=e.intentos+1,
                       proximo_intento_at=clock_timestamp()+LEAST(INTERVAL '6 hours', INTERVAL '2 minutes'*power(2,e.intentos))
                  FROM (SELECT solicitud_id,destino FROM public.solicitud_consumidor_emails
                         WHERE %s AND proximo_intento_at<=clock_timestamp()
                         ORDER BY proximo_intento_at,solicitud_id,destino LIMIT 1 FOR UPDATE SKIP LOCKED) due
                 WHERE e.solicitud_id=due.solicitud_id AND e.destino=due.destino
                RETURNING e.solicitud_id,e.destino,e.intentos
                """.formatted(PENDING), (rs, row) -> new Claim(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3)));
        if (claims.isEmpty()) return false;
        Claim claim = claims.getFirst();
        Notice notice = notice(claim.request());
        if (deliver(claim, notice) == EmailDeliveryOutcome.ACCEPTED) {
            jdbc.update("UPDATE public.solicitud_consumidor_emails SET aceptado_at=clock_timestamp() WHERE solicitud_id=? AND destino=?",
                    claim.request(), claim.target());
        } else if (claim.attempt() >= MAX_ATTEMPTS) {
            LOG.error("El email de un pedido público no salió después de {} intentos: {} ({}).", MAX_ATTEMPTS, notice.code(),
                    claim.target());
        }
        return true;
    }

    private EmailDeliveryOutcome deliver(Claim claim, Notice notice) {
        boolean toOperator = "OPERADOR".equals(claim.target());
        String recipient = toOperator ? operatorEmail : notice.email();
        var admission = guard.reserve(recipient, EmailDeliveryGuard.Channel.ACCOUNT);
        if (!admission.admitted()) return EmailDeliveryOutcome.UNAVAILABLE;
        var content = toOperator ? ConsumerRequestEmailTemplate.forOperator(notice, account(notice.email()), calendar.zone())
                : ConsumerRequestEmailTemplate.forRequester(notice, operatorEmail);
        // The sender reads no mail: each side answers the other.
        return sender.enviarReservado(admission.permit(), recipient, content.subject(), content.plainText(), content.html(),
                toOperator ? notice.email() : operatorEmail);
    }

    private Notice notice(UUID id) {
        return jdbc.queryForObject("SELECT codigo,tipo,email,motivo,created_at FROM public.solicitudes_consumidor WHERE id=?",
                (rs, row) -> new Notice(rs.getString(1), ConsumerRequestType.valueOf(rs.getString(2)), rs.getString(3),
                        rs.getString(4), rs.getTimestamp(5).toInstant()), id);
    }

    /** What the operator needs in order to answer, read when the email leaves. */
    private Optional<Account> account(String email) {
        return jdbc.query("""
                SELECT t.id,t.nombre,u.role,s.plan,s.estado,
                       s.mp_preapproval_id IS NOT NULL AND lower(COALESCE(s.mp_status,'')) NOT IN ('canceled','cancelled'),
                       (SELECT max(p.approved_at) FROM public.subscription_payments p WHERE p.suscripcion_id=s.id)
                  FROM public.users u
                  JOIN public.talleres t ON t.id=u.taller_id
                  LEFT JOIN public.suscripciones s ON s.taller_id=t.id
                 WHERE u.email=? LIMIT 1
                """, (rs, row) -> new Account(rs.getLong(1), rs.getString(2), "ADMIN".equals(rs.getString(3)), rs.getString(4),
                rs.getString(5), rs.getBoolean(6), instant(rs.getTimestamp(7))), email).stream().findFirst();
    }

    /** Time until the next attempt; empty when nothing is pending. */
    Optional<Duration> nextDue() {
        return Optional.ofNullable(jdbc.queryForObject("SELECT CEIL(EXTRACT(EPOCH FROM min(proximo_intento_at)-clock_timestamp())*1000)"
                        + " FROM public.solicitud_consumidor_emails WHERE " + PENDING, BigDecimal.class))
                .map(millis -> Duration.ofMillis(Math.max(0, millis.longValue())));
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private record Claim(UUID request, String target, int attempt) { }

    record Notice(String code, ConsumerRequestType type, String email, String reason, Instant receivedAt) {
        @Override public String toString() { return "ConsumerRequestNotice[" + code + "]"; }
    }

    /** @param renews Mercado Pago has a subscription of this workshop that was not cancelled */
    record Account(long workshopId, String workshop, boolean owner, String plan, String status, boolean renews,
                   Instant lastPaymentAt) {
        @Override public String toString() { return "ConsumerRequestAccount[" + workshopId + "]"; }
    }
}
