package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.SubscriptionPayment;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.SubscriptionProviderLink;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/** Pure, time-aware projection shared by reads, feature gates, limits and checkout. */
@Component
public class SubscriptionEntitlementPolicy {
    /** Time a renewal that was not cancelled keeps PRO past the paid date while the charge arrives. */
    public static final Duration MARGIN = Duration.ofDays(3);

    public boolean tieneAccesoPro(PlanType plan, EstadoSuscripcion estado) {
        // Plan/status alone can establish a trial, never payment evidence.
        return estado == EstadoSuscripcion.TRIAL;
    }

    /**
     * @param today the business (Argentine) date: a trial whose last day is before it has ended, even if the
     *              03:00 job has not persisted that yet.
     */
    public Entitlement resolve(Suscripcion subscription, SubscriptionProviderLink current,
                               boolean closureBlocked, Instant now, LocalDate today) {
        return resolve(subscription, current, closureBlocked, false, now, today);
    }

    /** @param refundedWhileClosed the stored plan cannot change while the account is closed, so a refund is read here */
    public Entitlement resolve(Suscripcion subscription, SubscriptionProviderLink current, boolean closureBlocked,
                               boolean refundedWhileClosed, Instant now, LocalDate today) {
        boolean operational = isOperational(subscription);
        boolean bound = isCurrentBinding(subscription, current);
        boolean carried = carriesPaidTerm(subscription, current);
        Instant paidThrough = paidThrough(subscription, current);
        // Opening a payment page does not start the renewal again: Mercado Pago has to authorize it.
        boolean renewalCanceled = bound && current.getCancellationConfirmedAt() != null
                || carried && !hasStatus(current, "authorized", "paused")
                // Closing the account stopped it, and restoring the workshop does not start it again.
                || closureBlocked;
        PlanType plan = subscription.getPlan();
        EstadoSuscripcion state = subscription.getEstado();
        if (!operational) {
            return new Entitlement(plan, state, paidThrough, renewalCanceled, false, false);
        }
        LocalDate courtesyUntil = subscription.getCortesiaProHasta();
        if (courtesyUntil != null && !courtesyUntil.isBefore(today)) {
            // Courtesy is an OR on top of the stored subscription: it never reads or writes MercadoPago fields.
            return new Entitlement(PlanType.PRO, EstadoSuscripcion.ACTIVA, paidThrough, renewalCanceled,
                    true, true, courtesyUntil);
        }
        if (state == EstadoSuscripcion.TRIAL) {
            LocalDate lastDay = subscription.getFechaFinTrial();
            if (lastDay != null && lastDay.isBefore(today)) {
                // Same result the cron leaves behind: ordinary FREE with its monthly quota.
                return new Entitlement(PlanType.FREE, EstadoSuscripcion.ACTIVA, null, renewalCanceled, false, true);
            }
            return new Entitlement(plan, state, null, renewalCanceled, true, true);
        }
        // The margin only lengthens a term that would still grant PRO: a refunded one ends at once.
        boolean granting = plan == PlanType.PRO && state == EstadoSuscripcion.ACTIVA;
        Instant until = paidThrough == null ? null
                : granting && !closureBlocked ? accessUntil(paidThrough, current) : paidThrough;
        if (until != null && (refundedWhileClosed || !now.isBefore(until))) {
            return new Entitlement(PlanType.FREE, EstadoSuscripcion.ACTIVA,
                    paidThrough, renewalCanceled, false, true);
        }
        boolean pro = granting && until != null;
        if (plan == PlanType.PRO && state == EstadoSuscripcion.ACTIVA && !pro) {
            state = EstadoSuscripcion.VENCIDA;
        }
        // An unpaid PRO is never worse than the free plan: its monthly quota still applies.
        return new Entitlement(plan, state, paidThrough, renewalCanceled, pro, true);
    }

    /**
     * Whoever starts a cancelled renewal again keeps the days already paid. They stay tied to the subscription that
     * charged them until the new one charges, so nothing that happens to the new one can take them away.
     */
    public static boolean carriesPaidTerm(Suscripcion subscription, SubscriptionProviderLink link) {
        SubscriptionProviderLink paidLink = subscription.getProPaidProviderLink();
        return paidLink != null && paidLink.getId() != null && subscription.getProPaidThrough() != null
                && subscription.getId() != null && link != null && link.isCurrent() && link.getId() != null
                && "MERCADO_PAGO".equals(link.getProvider()) && link.getSuscripcion() != null
                && Objects.equals(subscription.getId(), link.getSuscripcion().getId())
                && !Objects.equals(paidLink.getId(), link.getId());
    }

    public static Instant paidThrough(Suscripcion subscription, SubscriptionProviderLink link) {
        if (carriesPaidTerm(subscription, link)) return subscription.getProPaidThrough();
        SubscriptionProviderLink paidLink = subscription.getProPaidProviderLink();
        return isCurrentBinding(subscription, link) && paidLink != null
                && Objects.equals(paidLink.getId(), link.getId())
                ? subscription.getProPaidThrough() : null;
    }

    /** The margin waits for a charge: a cancelled, paused or never confirmed renewal ends on the paid date. */
    public static Instant accessUntil(Instant paidThrough, SubscriptionProviderLink link) {
        return !renewalStopped(link) && hasStatus(link, "authorized") ? paidThrough.plus(MARGIN) : paidThrough;
    }

    private static boolean hasStatus(SubscriptionProviderLink link, String... statuses) {
        for (String status : statuses) if (status.equalsIgnoreCase(link.getStatus())) return true;
        return false;
    }

    public static boolean renewalStopped(SubscriptionProviderLink link) {
        return link.getCancellationConfirmedAt() != null || "canceled".equalsIgnoreCase(link.getStatus())
                || "cancelled".equalsIgnoreCase(link.getStatus());
    }

    /** The workshop got its money back, by a refund (also a partial one) or a chargeback the seller did not win. */
    public static boolean wasGivenBack(SubscriptionPayment payment) {
        String status = payment.getPaymentStatus();
        return status != null && switch (status) {
            case "cancelled", "canceled", "refunded", "partially_refunded" -> true;
            case "charged_back" -> !"reimbursed".equals(payment.getStatusDetail());
            default -> false;
        };
    }

    /** What the plan screen needs to explain a late or rejected renewal. */
    public RenewalNotice renewalNotice(Suscripcion subscription, SubscriptionProviderLink current,
                                       SubscriptionPayment latest, Entitlement entitlement, Instant now) {
        if (!isCurrentBinding(subscription, current) || entitlement.renovacionCancelada() || renewalStopped(current)) {
            return RenewalNotice.NONE;
        }
        // A rejection from before this subscription was contracted says nothing about its charges.
        boolean rejected = latest != null && "rejected".equals(latest.getPaymentStatus())
                && (latest.getCreatedAt() == null || current.getCreatedAt() == null
                    || !latest.getCreatedAt().isBefore(current.getCreatedAt()));
        Instant paidThrough = entitlement.accesoProHasta();
        boolean proFromPayment = entitlement.tieneAccesoPro() && entitlement.cortesiaProHasta() == null
                && entitlement.estado() != EstadoSuscripcion.TRIAL && paidThrough != null;
        Instant marginUntil = proFromPayment && hasStatus(current, "authorized") && (rejected || !now.isBefore(paidThrough))
                ? paidThrough.plus(MARGIN) : null;
        return new RenewalNotice(rejected, marginUntil);
    }

    public record RenewalNotice(boolean cobroRechazado, Instant margenHasta) {
        public static final RenewalNotice NONE = new RenewalNotice(false, null);
    }

    public static boolean isCurrentBinding(Suscripcion subscription, SubscriptionProviderLink link) {
        return subscription.getId() != null && link != null && link.isCurrent() && link.getId() != null
                && subscription.getMpPreapprovalId() != null && !subscription.getMpPreapprovalId().isBlank()
                && subscription.getMpExternalReference() != null && !subscription.getMpExternalReference().isBlank()
                && "MERCADO_PAGO".equals(link.getProvider()) && link.getSuscripcion() != null
                && Objects.equals(subscription.getId(), link.getSuscripcion().getId())
                && Objects.equals(subscription.getMpPreapprovalId(), link.getExternalSubscriptionId())
                && Objects.equals(subscription.getMpExternalReference(), link.getExternalReference());
    }

    public static boolean isOperational(Suscripcion subscription) {
        var workshop = subscription.getTaller();
        return workshop != null && Boolean.TRUE.equals(workshop.getActivo())
                && "ABIERTO".equals(workshop.getCierreEstado());
    }

    public record Entitlement(PlanType plan, EstadoSuscripcion estado, Instant accesoProHasta,
                              boolean renovacionCancelada, boolean tieneAccesoPro,
                              boolean permiteReparaciones, LocalDate cortesiaProHasta) {
        public Entitlement(PlanType plan, EstadoSuscripcion estado, Instant accesoProHasta,
                           boolean renovacionCancelada, boolean tieneAccesoPro, boolean permiteReparaciones) {
            this(plan, estado, accesoProHasta, renovacionCancelada, tieneAccesoPro, permiteReparaciones, null);
        }
    }
}
