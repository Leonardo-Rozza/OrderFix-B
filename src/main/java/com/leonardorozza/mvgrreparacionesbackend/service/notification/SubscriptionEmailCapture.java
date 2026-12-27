package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.SubscriptionProviderLink;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.service.email.SubscriptionEmailType;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.SubscriptionEntitlementPolicy;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * Records plan emails in the transaction that changes the subscription. Reconciliation re-applies past invoices,
 * so callers report real transitions only, old ones are ignored and the unique key makes each event single.
 * Missing optional data skips the email and never fails the payment.
 */
@Service
public class SubscriptionEmailCapture {
    static final Duration RECENT = Duration.ofDays(7);

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final SubscriptionEmailSettings settings;
    private final ApplicationEventPublisher events;

    public SubscriptionEmailCapture(JdbcTemplate jdbc, Clock clock, SubscriptionEmailSettings settings,
                                    ApplicationEventPublisher events) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.clock = Objects.requireNonNull(clock);
        this.settings = Objects.requireNonNull(settings);
        this.events = Objects.requireNonNull(events);
    }

    /** Published inside the capturing transaction; delivery only starts after it commits. */
    public record Queued() { }

    /** An invoice got its first verified approval. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void paymentApproved(Suscripcion subscription, SubscriptionProviderLink link, String invoiceId,
                                String previousStatus, BigDecimal amount, String currency, Instant approvedAt) {
        if (!settings.active() || !recent(approvedAt) || amount == null || currency == null
                || subscription.getEstado() == EstadoSuscripcion.VENCIDA) return;
        Instant paidThrough = SubscriptionEntitlementPolicy.paidThrough(subscription, link);
        if (paidThrough == null) return;
        insert(subscription, approvalType(subscription.getId(), link, invoiceId, previousStatus, approvedAt),
                invoiceKey(invoiceId), amount, currency, paidThrough);
    }

    /**
     * The stored payment status of a current invoice just became rejected.
     *
     * @param accessUntil end of the margin, or null when no paid term keeps PRO
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void chargeRejected(Suscripcion subscription, String invoiceId, BigDecimal amount, String currency,
                               Instant rejectedAt, Instant accessUntil) {
        if (!settings.active() || !recent(rejectedAt) || amount == null || currency == null) return;
        insert(subscription, SubscriptionEmailType.COBRO_RECHAZADO, invoiceKey(invoiceId), amount, currency,
                accessUntil);
    }

    /** A cancellation was confirmed for the first time while the paid month is running. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void renewalCancelled(Suscripcion subscription, Long linkId, Instant paidThrough) {
        if (!settings.active() || linkId == null || paidThrough == null) return;
        insert(subscription, SubscriptionEmailType.RENOVACION_CANCELADA, "link:" + linkId, null, null, paidThrough);
    }

    /** The founder months are paid and Mercado Pago already has the regular amount for the next charge. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void priceChanging(Suscripcion subscription, Long linkId, BigDecimal amount, String currency) {
        Instant nextCharge = subscription.getMpNextPaymentAt();
        if (!settings.active() || linkId == null || nextCharge == null || !nextCharge.isAfter(clock.instant())) return;
        insert(subscription, SubscriptionEmailType.PRECIO_POR_CAMBIAR, "link:" + linkId, amount, currency, nextCharge);
    }

    static String invoiceKey(String invoiceId) {
        return "invoice:" + invoiceId;
    }

    private boolean recent(Instant happenedAt) {
        return happenedAt != null && !happenedAt.isBefore(clock.instant().minus(RECENT));
    }

    record PreviousApproval(Instant approvedAt, String status, String detail, boolean stopped) {
        Instant paidUntil() {
            return approvedAt.atZone(ZoneOffset.UTC).plusMonths(1).toInstant();
        }

        /** A renewal started again before its paid days ended never stopped for the workshop. */
        PreviousApproval followedBy(Instant contractedAt) {
            return stopped && contractedAt != null && contractedAt.isBefore(paidUntil())
                    ? new PreviousApproval(approvedAt, status, detail, false) : this;
        }
    }

    private SubscriptionEmailType approvalType(Long subscriptionId, SubscriptionProviderLink link, String invoiceId,
                                               String previousStatus, Instant approvedAt) {
        var previous = jdbc.query("""
                SELECT p.approved_at, p.payment_status, p.status_detail,
                       l.cancellation_confirmed_at IS NOT NULL
                           OR COALESCE(lower(l.status), '') IN ('canceled', 'cancelled') AS stopped
                  FROM public.subscription_payments p
                  LEFT JOIN public.subscription_provider_links l ON l.id = p.provider_link_id
                 WHERE p.suscripcion_id = ? AND p.external_authorized_payment_id <> ?
                   AND p.approved_at IS NOT NULL AND p.approved_at < ?
                 ORDER BY p.approved_at DESC LIMIT 1
                """, (row, index) -> new PreviousApproval(row.getTimestamp(1).toInstant(), row.getString(2),
                        row.getString(3), row.getBoolean(4)),
                subscriptionId, invoiceId, Timestamp.from(approvedAt));
        if (previous.isEmpty()) return SubscriptionEmailType.PRO_ACTIVADO;
        PreviousApproval last = previous.getFirst().followedBy(link.getCreatedAt());
        boolean rejected = "rejected".equals(previousStatus)
                || rejectedSince(subscriptionId, invoiceId, last.approvedAt());
        return typeAfter(last, rejected, approvedAt);
    }

    /** A later approval: recovered when something was wrong before it, otherwise an ordinary renewal. */
    static SubscriptionEmailType typeAfter(PreviousApproval last, boolean rejectedSince, Instant approvedAt) {
        Instant end = last.paidUntil();
        if (!last.stopped()) end = end.plus(SubscriptionEntitlementPolicy.MARGIN);
        return rejectedSince || !approvedAt.isBefore(end) || removedAccess(last)
                ? SubscriptionEmailType.PRO_RECUPERADO : SubscriptionEmailType.PAGO_RECIBIDO;
    }

    private static boolean removedAccess(PreviousApproval approval) {
        return approval.status() != null && switch (approval.status()) {
            case "cancelled", "canceled", "refunded", "partially_refunded" -> true;
            case "charged_back" -> !"reimbursed".equals(approval.detail());
            default -> false;
        };
    }

    /** A retried charge reuses its invoice row, so the recorded rejection email is evidence too. */
    private boolean rejectedSince(Long subscriptionId, String invoiceId, Instant since) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM public.subscription_payments
                               WHERE suscripcion_id = ? AND payment_status = 'rejected'
                                 AND external_authorized_payment_id <> ?
                                 AND COALESCE(provider_modified_at, updated_at) > ?)
                    OR EXISTS(SELECT 1 FROM public.suscripcion_email_eventos e
                                JOIN public.suscripciones s ON s.taller_id = e.taller_id
                               WHERE s.id = ? AND e.tipo = 'COBRO_RECHAZADO' AND e.clave = ?)
                """, Boolean.class, subscriptionId, invoiceId, Timestamp.from(since),
                subscriptionId, invoiceKey(invoiceId)));
    }

    private void insert(Suscripcion subscription, SubscriptionEmailType type, String key, BigDecimal amount,
                        String currency, Instant date) {
        if (!SubscriptionEntitlementPolicy.isOperational(subscription)) return;
        enqueue(subscription.getTaller().getId(), type, key, amount, currency, date);
    }

    /** Also used by the dated scan, inside its own transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(Long workshopId, SubscriptionEmailType type, String key, BigDecimal amount,
                        String currency, Instant date) {
        if (!settings.active() || workshopId == null) return;
        int inserted = jdbc.update("""
                INSERT INTO public.suscripcion_email_eventos
                    (id, taller_id, tipo, clave, monto, moneda, fecha_referencia)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (taller_id, tipo, clave) DO NOTHING
                """, UUID.randomUUID(), workshopId, type.name(), key, amount, currency,
                date == null ? null : Timestamp.from(date.truncatedTo(ChronoUnit.MICROS)));
        if (inserted == 1) events.publishEvent(new Queued());
    }
}
