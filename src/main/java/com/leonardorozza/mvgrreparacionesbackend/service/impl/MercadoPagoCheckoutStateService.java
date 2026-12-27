package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureGate;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureEffects;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.PagoException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.SubscriptionProviderLink;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionProviderLinkRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.CheckoutResponseDto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoPreapprovalResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
public class MercadoPagoCheckoutStateService {

    private static final String PROVIDER = "MERCADO_PAGO";
    /** The days until the first charge are counted when the checkout is created, so it is not reused for long. */
    static final Duration REACTIVATION_CHECKOUT_LIFE = Duration.ofHours(1);

    private final SuscripcionRepository suscripcionRepository;
    private final SubscriptionProviderLinkRepository linkRepository;
    private final MercadoPagoProperties properties;
    private final Clock clock;
    private final WorkshopClosureGate closureGate;
    private final WorkshopClosureEffects closureEffects;
    private final SubscriptionEntitlementService entitlementService;
    private final ProPricingService pricing;
    private final BusinessCalendar calendar;

    @Transactional
    public CheckoutPreparation prepare(Long tallerId) {
        closureGate.requireOperational(tallerId);
        if(closureEffects.blocksWorkshopRenewal(tallerId))
            throw new ConflictException("La renovación anterior necesita revisión antes de iniciar otra suscripción.");
        Suscripcion suscripcion = suscripcionRepository.findByTallerIdForUpdate(tallerId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "El taller no tiene una suscripción asociada."));

        SubscriptionProviderLink current = linkRepository
                .findFirstBySuscripcionIdAndCurrentTrueOrderByIdDesc(suscripcion.getId())
                .orElse(null);

        if (current != null) {
            current = linkRepository.findByIdForUpdate(current.getId()).orElseThrow();
        }
        boolean retiredByClosure=current!=null && closureEffects.blocksRenewal(current.getId());
        if(retiredByClosure && !closureEffects.cancellationConfirmed(current.getId())) {
            throw new ConflictException("Todavía no confirmamos en Mercado Pago la cancelación de la renovación anterior. "
                    + "Probá de nuevo en unos minutos; si sigue igual, escribinos.");
        }
        String currentStatus = current == null ? null : normalize(current.getStatus());
        ContractedPrice offered = pricing.offer(suscripcion).price();
        // What the workshop sees now is what it is charged: an unpaid checkout with other terms is not reused.
        boolean outdated = !retiredByClosure && current != null && isCheckoutInProgressStatus(currentStatus)
                && (!ContractedPrice.of(current, properties).sameTermsAs(offered)
                    || "pending".equals(currentStatus) && isOldReactivation(suscripcion, current));
        if (outdated && hasText(current.getExternalSubscriptionId())) {
            return CheckoutPreparation.outdated(current.getId());
        }
        if (!retiredByClosure && current != null && "pending".equals(currentStatus)
                && hasText(current.getExternalSubscriptionId()) && hasText(current.getCheckoutUrl())) {
            return CheckoutPreparation.existing(current.getId(), new CheckoutResponseDto(
                    current.getExternalSubscriptionId(), current.getCheckoutUrl()));
        }
        if (!retiredByClosure && current != null && isCheckoutInProgressStatus(currentStatus)) {
            if ("creating".equals(currentStatus) && leaseIsActive(current)) {
                throw new ConflictException(
                        "El checkout de Mercado Pago ya se está creando. Esperá unos segundos y reintentá.");
            }
        }
        if (outdated) {
            // Its payment page never reached anybody, so there is nothing to cancel in Mercado Pago.
            current.setStatus("canceled");
            currentStatus = "canceled";
        }
        if (!retiredByClosure && current != null && isCheckoutInProgressStatus(currentStatus)) {
            current.setStatus("creating");
            current.setUpdatedAt(clock.instant());
            linkRepository.save(current);
            suscripcion.setMpStatus("creating");
            suscripcionRepository.save(suscripcion);
            return CheckoutPreparation.pending(
                    current.getId(), suscripcion.getId(), payerEmail(suscripcion),
                    current.getExternalReference(), current.getIdempotencyKey(),
                    ContractedPrice.of(current, properties), firstCharge(suscripcion, current));
        }

        if (!retiredByClosure && current != null && !MercadoPagoPreapprovalClient.isCancelled(currentStatus)) {
            throw new ConflictException(
                    "Ya existe una suscripción de Mercado Pago vigente o pausada. Cancelala o reactivala antes de crear otra.");
        }
        var entitlement = entitlementService.resolve(suscripcion);
        boolean pro = entitlement.plan() == PlanType.PRO && entitlement.tieneAccesoPro();
        // The previous one is over in Mercado Pago or never reached it: it cannot charge again.
        boolean reactivation = pro && current != null && entitlement.renovacionCancelada()
                && entitlement.cortesiaProHasta() == null && entitlement.accesoProHasta() != null
                && (retiredByClosure || current.getCancellationConfirmedAt() != null || !hasText(current.getExternalSubscriptionId()));
        if (pro && !reactivation) {
            throw new ConflictException("El taller ya tiene una suscripción PRO activa.");
        }
        if (suscripcion.getPlan() == PlanType.PRO && !reactivation) {
            // Its paid term is over and its date is cleared below: opening a checkout must not read as an overdue PRO.
            suscripcion.setPlan(PlanType.FREE);
            suscripcion.setEstado(EstadoSuscripcion.ACTIVA);
        }
        if (current != null) {
            current.setCurrent(false);
            current.setUpdatedAt(clock.instant());
            linkRepository.save(current);
        }

        Instant now = clock.instant();
        SubscriptionProviderLink link = SubscriptionProviderLink.builder()
                .suscripcion(suscripcion)
                .provider(PROVIDER)
                .externalReference("ofx_" + UUID.randomUUID().toString().replace("-", ""))
                .idempotencyKey(UUID.randomUUID().toString())
                .status("creating")
                .current(true)
                .amount(offered.amount())
                .currency(offered.currency())
                .regularAmount(offered.regularAmount())
                .promoMonths(offered.promoMonths())
                .createdAt(now)
                .updatedAt(now)
                .build();
        linkRepository.saveAndFlush(link);

        if (!reactivation) {
            suscripcion.setProPaidThrough(null);
            suscripcion.setProPaidProviderLink(null);
            suscripcion.setMpLastPaymentAt(null);
            suscripcion.setMpLastAuthorizedPaymentId(null);
        }
        suscripcion.setMpExternalReference(link.getExternalReference());
        suscripcion.setMpStatus("creating");
        // El vínculo anterior queda en el historial; el estado actual empieza limpio.
        suscripcion.setMpPreapprovalId(null);
        suscripcion.setMpPayerId(null);
        suscripcion.setMpCheckoutInitPoint(null);
        suscripcion.setMpNextPaymentAt(null);
        suscripcion.setProximoCobro(null);
        suscripcionRepository.save(suscripcion);

        return CheckoutPreparation.pending(
                link.getId(), suscripcion.getId(), payerEmail(suscripcion),
                link.getExternalReference(), link.getIdempotencyKey(), offered, firstCharge(suscripcion, link));
    }

    private boolean isOldReactivation(Suscripcion subscription, SubscriptionProviderLink link) {
        return SubscriptionEntitlementPolicy.carriesPaidTerm(subscription, link)
                && !clock.instant().isBefore(link.getCreatedAt().plus(REACTIVATION_CHECKOUT_LIFE));
    }

    /**
     * When a renewal started again is charged for the first time: on the day the paid term ends. Null to charge at
     * once. Mercado Pago only counts whole days, so it is this same hour on that day.
     */
    private Instant firstCharge(Suscripcion subscription, SubscriptionProviderLink link) {
        if (!SubscriptionEntitlementPolicy.carriesPaidTerm(subscription, link)) return null;
        var now = clock.instant().atZone(calendar.zone());
        var lastPaidDay = subscription.getProPaidThrough().atZone(calendar.zone()).toLocalDate();
        long days = ChronoUnit.DAYS.between(now.toLocalDate(), lastPaidDay);
        return days <= 0 ? null : now.plusDays(days).toInstant();
    }

    @Transactional
    public CheckoutResponseDto complete(Long linkId, MercadoPagoPreapprovalResponse response) {
        SubscriptionProviderLink link = lockCheckoutLink(linkId);

        if (hasText(link.getExternalSubscriptionId())
                && !link.getExternalSubscriptionId().equals(response.id())) {
            throw new ConflictException("El checkout ya fue asociado a otra suscripción externa.");
        }

        link.setExternalSubscriptionId(response.id());
        link.setCheckoutUrl(response.initPoint());
        boolean stoppedLocally = link.getCancellationConfirmedAt() != null
                || MercadoPagoPreapprovalClient.isCancelled(normalize(link.getStatus()));
        String observedStatus = stoppedLocally ? "canceled" : normalize(response.status());
        link.setStatus(observedStatus);
        link.setUpdatedAt(clock.instant());
        linkRepository.save(link);

        // A late acknowledgement remains durable even after restriction or replacement.
        if (!link.isCurrent()) return new CheckoutResponseDto(response.id(), response.initPoint());
        Suscripcion suscripcion = link.getSuscripcion();
        suscripcion.setMpPreapprovalId(response.id());
        suscripcion.setMpExternalReference(link.getExternalReference());
        suscripcion.setMpCheckoutInitPoint(response.initPoint());
        suscripcion.setMpStatus(observedStatus);
        if (stoppedLocally) {
            suscripcion.setMpNextPaymentAt(null);
            suscripcion.setProximoCobro(null);
        }
        suscripcionRepository.save(suscripcion);

        return new CheckoutResponseDto(response.id(), response.initPoint());
    }

    @Transactional
    public void markAttemptFailed(Long linkId) {
        if (linkRepository.findById(linkId).isEmpty()) return;
        SubscriptionProviderLink link = lockCheckoutLink(linkId);
        if (link.getCancellationConfirmedAt() != null) return;
        if ("creating".equals(normalize(link.getStatus()))) {
            link.setStatus("retryable");
            link.setUpdatedAt(clock.instant());
            linkRepository.save(link);
            if (!link.isCurrent()) return;
            Suscripcion suscripcion = link.getSuscripcion();
            suscripcion.setMpStatus("retryable");
            suscripcionRepository.save(suscripcion);
        }
    }

    private SubscriptionProviderLink lockCheckoutLink(Long linkId) {
        var observed = linkRepository.findById(linkId)
                .orElseThrow(() -> new PagoException("No se encontró el checkout local preparado."));
        var subscription = suscripcionRepository.findByTallerIdForUpdate(observed.getSuscripcion().getTaller().getId())
                .orElseThrow(() -> new PagoException("No se encontró la suscripción local preparada."));
        var link = linkRepository.findByIdForUpdate(linkId).orElseThrow();
        if (!java.util.Objects.equals(subscription.getId(), link.getSuscripcion().getId())) {
            throw new ConflictException("El vínculo del checkout cambió durante la operación.");
        }
        return link;
    }

    /** Called after complete commits: denying delivery must never roll back the provider identifier. */
    @Transactional(readOnly = true)
    public void requireCheckoutDelivery(Long tallerId,Long linkId) {
        closureGate.requireOperational(tallerId);
        if(linkId==null || linkId<=0 || closureEffects.blocksWorkshopRenewal(tallerId) || closureEffects.blocksRenewal(linkId))
            throw new ConflictException("El checkout anterior quedó incluido en el cierre del taller.");
    }

    private String payerEmail(Suscripcion suscripcion) {
        String email = suscripcion.getTaller().getEmailContacto();
        if (!hasText(email)) {
            throw new BadRequestException(
                    "El taller necesita un email de contacto antes de iniciar la suscripción.");
        }
        return email.trim();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String normalize(String value) {
        return value == null ? null : value.trim().toLowerCase(Locale.ROOT);
    }

    private boolean leaseIsActive(SubscriptionProviderLink link) {
        if (link.getUpdatedAt() == null) {
            return false;
        }
        Duration lease = properties.getConnectTimeout()
                .plus(properties.getReadTimeout())
                .plusSeconds(5);
        return Duration.between(link.getUpdatedAt(), clock.instant()).compareTo(lease) < 0;
    }

    private boolean isCheckoutInProgressStatus(String status) {
        return "creating".equals(status) || "retryable".equals(status) || "pending".equals(status);
    }

    public record CheckoutPreparation(
            boolean existing,
            CheckoutResponseDto existingResponse,
            Long linkId,
            Long suscripcionId,
            String payerEmail,
            String externalReference,
            String idempotencyKey,
            ContractedPrice price,
            boolean outdated,
            Instant firstCharge
    ) {
        static CheckoutPreparation existing(Long linkId, CheckoutResponseDto response) {
            return new CheckoutPreparation(true, response, linkId, null, null, null, null, null, false, null);
        }

        /** An unpaid checkout whose price or first charge is no longer the offered one: cancel it in Mercado Pago and prepare again. */
        static CheckoutPreparation outdated(Long linkId) {
            return new CheckoutPreparation(false, null, linkId, null, null, null, null, null, true, null);
        }

        static CheckoutPreparation pending(
                Long linkId,
                Long suscripcionId,
                String payerEmail,
                String externalReference,
                String idempotencyKey,
                ContractedPrice price,
                Instant firstCharge) {
            return new CheckoutPreparation(false, null, linkId, suscripcionId, payerEmail,
                    externalReference, idempotencyKey, price, false, firstCharge);
        }
    }
}
