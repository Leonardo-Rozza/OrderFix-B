package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.SubscriptionProviderLink;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionProviderLinkRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.email.SubscriptionEmailType;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.SubscriptionEntitlementPolicy;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.SubscriptionEntitlementService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Notices that come from a date instead of a billing change. Runs once after startup and daily at 10:00 business
 * time; the unique key makes each notice single however often it runs.
 */
@Component
public class SubscriptionNoticeScan {
    private static final Logger LOG = LoggerFactory.getLogger(SubscriptionNoticeScan.class);
    /** "About to end" means this long or less; a later cancellation just confirmed it, so it gets no second one. */
    static final Duration ENDING_SOON = Duration.ofDays(3);
    private static final int PAGE = 200;

    private final SubscriptionEmailSettings settings;
    private final SubscriptionEmailCapture capture;
    private final SuscripcionRepository subscriptions;
    private final SubscriptionProviderLinkRepository links;
    private final SubscriptionEntitlementService entitlements;
    private final BusinessCalendar calendar;
    private final Clock clock;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public SubscriptionNoticeScan(SubscriptionEmailSettings settings, SubscriptionEmailCapture capture,
            SuscripcionRepository subscriptions, SubscriptionProviderLinkRepository links,
            SubscriptionEntitlementService entitlements, BusinessCalendar calendar, Clock clock, JdbcTemplate jdbc,
            PlatformTransactionManager manager) {
        this.settings = settings;
        this.capture = capture;
        this.subscriptions = subscriptions;
        this.links = links;
        this.entitlements = entitlements;
        this.calendar = calendar;
        this.clock = clock;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(manager);
    }

    @Scheduled(cron = "0 0 10 * * *", zone = "${app.business-zone:America/Argentina/Buenos_Aires}")
    public void scan() {
        if (!settings.active()) return;
        Instant now = clock.instant();
        LocalDate today = calendar.hoy();
        // Wider than any rule below, which decide on each subscription.
        Timestamp from = Timestamp.from(now.minus(SubscriptionEmailCapture.RECENT)
                .minus(SubscriptionEntitlementPolicy.MARGIN));
        Timestamp until = Timestamp.from(now.plus(ENDING_SOON));
        long after = 0;
        List<Long> page;
        do {
            page = jdbc.queryForList("""
                    SELECT s.id FROM public.suscripciones s JOIN public.talleres t ON t.id = s.taller_id
                     WHERE s.id > ? AND t.activo AND t.cierre_estado = 'ABIERTO'
                       AND ((s.estado = 'TRIAL' AND s.fecha_fin_trial BETWEEN ? AND ?)
                            OR s.pro_paid_through BETWEEN ? AND ?)
                     ORDER BY s.id LIMIT ?
                    """, Long.class, after, today, today.plusDays(ENDING_SOON.toDays()), from, until, PAGE);
            for (Long id : page) {
                try {
                    transaction.executeWithoutResult(status ->
                            subscriptions.findById(id).ifPresent(subscription -> evaluate(subscription, now, today)));
                } catch (RuntimeException failure) {
                    LOG.warn("Subscription notice skipped for subscription {}; the next scan retries it. Cause: {}", id, FailureCause.of(failure));
                }
                after = id;
            }
        } while (page.size() == PAGE);
    }

    private void evaluate(Suscripcion subscription, Instant now, LocalDate today) {
        var entitlement = entitlements.resolve(subscription);
        if (entitlement.cortesiaProHasta() != null) return;
        Long workshopId = subscription.getTaller().getId();
        if (subscription.getEstado() == EstadoSuscripcion.TRIAL) {
            trial(subscription.getFechaFinTrial(), workshopId, today);
            return;
        }
        var link = links.findFirstBySuscripcionIdAndCurrentTrueOrderByIdDesc(subscription.getId()).orElse(null);
        if (link == null) return;
        Instant paidThrough = SubscriptionEntitlementPolicy.paidThrough(subscription, link);
        if (paidThrough == null) return;
        String key = "paid:" + paidThrough.truncatedTo(ChronoUnit.MICROS);
        if (entitlement.tieneAccesoPro()) {
            Instant cancelledAt = !entitlement.renovacionCancelada() ? null
                    : SubscriptionEntitlementPolicy.carriesPaidTerm(subscription, link)
                            ? subscription.getProPaidProviderLink().getCancellationConfirmedAt()
                            : link.getCancellationConfirmedAt();
            // Without a date it was stopped by closing the account, and no other email announced this end.
            if (entitlement.renovacionCancelada() && now.isBefore(paidThrough)
                    && !paidThrough.isAfter(now.plus(ENDING_SOON))
                    && (cancelledAt == null || cancelledAt.isBefore(paidThrough.minus(ENDING_SOON)))) {
                capture.enqueue(workshopId, SubscriptionEmailType.PRO_POR_TERMINAR, key, null, null, paidThrough);
            }
            return;
        }
        Instant end = entitlement.renovacionCancelada() ? paidThrough
                : SubscriptionEntitlementPolicy.accessUntil(paidThrough, link);
        if (!end.isAfter(now) && end.isAfter(now.minus(SubscriptionEmailCapture.RECENT))
                && ranOut(subscription)) {
            capture.enqueue(workshopId, SubscriptionEmailType.PRO_TERMINADO, key, null, null, paidThrough);
        }
    }

    /** A refund or chargeback removed access earlier: nothing ran out on this date. */
    private boolean ranOut(Suscripcion subscription) {
        return !Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM public.subscription_payments
                               WHERE suscripcion_id = ? AND external_authorized_payment_id = ?
                                 AND (payment_status IN ('cancelled', 'canceled', 'refunded', 'partially_refunded')
                                      OR (payment_status = 'charged_back'
                                          AND COALESCE(status_detail, '') <> 'reimbursed')))
                """, Boolean.class, subscription.getId(), subscription.getMpLastAuthorizedPaymentId()));
    }

    private void trial(LocalDate lastDay, Long workshopId, LocalDate today) {
        if (lastDay == null || lastDay.isBefore(today) || lastDay.isAfter(today.plusDays(ENDING_SOON.toDays()))) return;
        // Checked here so that an owner who verifies later still gets it.
        boolean verified = jdbc.queryForList("""
                SELECT email_verificado FROM public.users
                 WHERE taller_id = ? AND role = 'ADMIN' AND active ORDER BY id LIMIT 1
                """, Boolean.class, workshopId).stream().anyMatch(Boolean.TRUE::equals);
        if (!verified) return;
        capture.enqueue(workshopId, SubscriptionEmailType.PRUEBA_POR_TERMINAR, "trial:" + lastDay, null, null,
                lastDay.atStartOfDay(calendar.zone()).toInstant());
    }
}
