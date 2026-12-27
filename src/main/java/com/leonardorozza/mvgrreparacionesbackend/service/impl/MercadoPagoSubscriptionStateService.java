package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.PagoException;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureEffects;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.SubscriptionPayment;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.SubscriptionProviderLink;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionPaymentRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionProviderLinkRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoAuthorizedPaymentResponse;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoPreapprovalResponse;
import com.leonardorozza.mvgrreparacionesbackend.service.notification.SubscriptionEmailCapture;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.MercadoPagoApprovedPaymentEvidenceClient.ApprovedPaymentEvidence;

@Service
@RequiredArgsConstructor
@Slf4j
public class MercadoPagoSubscriptionStateService {

    private static final String PROVIDER = "MERCADO_PAGO";
    /** Two charges closer than this pay the same month: a late one is collected within days, the next comes a month later. */
    private static final Duration SAME_MONTH = Duration.ofDays(15);

    private final SubscriptionProviderLinkRepository linkRepository;
    private final SubscriptionPaymentRepository paymentRepository;
    private final SuscripcionRepository suscripcionRepository;
    private final MercadoPagoResponseValidator responseValidator;
    private final Clock clock;
    private final WorkshopClosureEffects closureEffects;
    private final BusinessCalendar calendar;
    private final SubscriptionEmailCapture emails;
    private final MercadoPagoProperties properties;

    @Transactional
    public void applyPreapproval(String dataId, MercadoPagoPreapprovalResponse response) {
        SubscriptionProviderLink observed = linkRepository.findFirstByProviderAndExternalSubscriptionId(PROVIDER, dataId)
                .or(() -> response == null || response.externalReference() == null
                        ? Optional.empty()
                        : linkRepository.findFirstByProviderAndExternalReference(PROVIDER, response.externalReference()))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No existe un vínculo local para la suscripción informada por Mercado Pago."));
        SubscriptionProviderLink link = lockLink(context(observed));

        responseValidator.validatePreapproval(response, dataId, link.getExternalReference(), price(link));

        if (link.getExternalSubscriptionId() != null
                && !link.getExternalSubscriptionId().equals(dataId)) {
            throw new PagoException("La referencia externa ya está asociada a otra suscripción.");
        }

        String observedStatus = normalize(response.status());
        // Mercado Pago writes it with two l; it is stored one way so nothing has to compare both.
        String status = renewalStoppedLocally(link) || isCanceledStatus(observedStatus) ? "canceled" : observedStatus;
        Instant now = clock.instant();
        boolean wasRenewing = isRenewing(link);
        link.setExternalSubscriptionId(dataId);
        link.setStatus(status);
        link.setUpdatedAt(now);
        linkRepository.save(link);

        if (!link.isCurrent()) {
            log.info("Estado MP histórico persistido sin modificar la suscripción vigente.");
            return;
        }

        Suscripcion suscripcion = link.getSuscripcion();
        suscripcion.setMpPreapprovalId(dataId);
        suscripcion.setMpExternalReference(link.getExternalReference());
        suscripcion.setMpStatus(status);
        if (response.payerId() != null && !response.payerId().isBlank()) {
            suscripcion.setMpPayerId(response.payerId());
        }
        if (!isCanceledStatus(status) && response.nextPaymentDate() != null) {
            Instant nextPayment = response.nextPaymentDate().toInstant();
            suscripcion.setMpNextPaymentAt(nextPayment);
            suscripcion.setProximoCobro(nextPayment.atZone(calendar.zone()).toLocalDate());
        }

        // New metadata is never mutated after restriction or on a closure-retired link.
        if (!isOperational(suscripcion) || closureEffects.blocksRenewal(link.getId())) {
            if (isOperational(suscripcion) && isCanceledStatus(status)) {
                downgradeToFree(suscripcion);
            }
            suscripcionRepository.save(suscripcion);
            return;
        }

        switch (status) {
            // A pause stops the next charges; the days already paid stay until their date.
            case "authorized", "paused" -> applyPaidAccess(suscripcion, link);
            case "canceled" -> {
                // A local abort can fence a late ACK, but cannot invent provider confirmation.
                boolean confirmedNow = isCanceledStatus(observedStatus) && confirmCancellation(link, now);
                retainPaidAccessOrDowngrade(suscripcion, link);
                if (confirmedNow && wasRenewing) noticeCancellation(suscripcion, link);
            }
            case "pending" -> closeUnlessPaidBefore(suscripcion, link);
            default -> {
                closeUnlessPaidBefore(suscripcion, link);
                log.warn("Estado de preapproval MP no reconocido; no se concede acceso (status={}).", status);
            }
        }
        noteRegularPrice(suscripcion, link, response, now);

        suscripcionRepository.save(suscripcion);
        log.info("Estado de suscripción MP aplicado al taller {}: {}.",
                suscripcion.getTaller().getId(), status);
    }

    @Transactional(readOnly = true)
    public PaymentContext paymentContext(String dataId, MercadoPagoAuthorizedPaymentResponse response) {
        if (response == null || response.preapprovalId() == null) {
            throw new PagoException("Respuesta inválida de Mercado Pago para la factura recurrente.");
        }
        var link = readLink(response.preapprovalId());
        responseValidator.validateAuthorizedPayment(response, dataId,
                link.getExternalSubscriptionId(), link.getExternalReference(), price(link));
        return context(link);
    }

    /** Legacy observation-only entry point; invoice status does not establish a paid term. */
    @Transactional
    public void applyAuthorizedPayment(String dataId, MercadoPagoAuthorizedPaymentResponse response) {
        applyAuthorizedPayment(dataId, response, paymentContext(dataId, response), null);
    }

    @Transactional
    public void applyAuthorizedPayment(String dataId, MercadoPagoAuthorizedPaymentResponse response,
                                       PaymentContext captured, ApprovedPaymentEvidence evidence) {
        if (response == null || captured == null) {
            throw new PagoException("Respuesta inválida de Mercado Pago para la factura recurrente.");
        }
        SubscriptionProviderLink link = lockLink(captured);

        responseValidator.validateAuthorizedPayment(
                response, dataId, link.getExternalSubscriptionId(), link.getExternalReference(), price(link));

        Instant now = clock.instant();
        Instant incomingStateUpdatedAt = paymentStateUpdatedAt(response, now);
        SubscriptionPayment existing = paymentRepository
                .findByProviderAndExternalAuthorizedPaymentIdForUpdate(PROVIDER, dataId)
                .orElse(null);
        MercadoPagoAuthorizedPaymentResponse.Payment remotePayment = response.payment();
        // Mercado Pago retries a rejected charge on the same invoice, possibly as a new payment.
        boolean retryable = existing != null && existing.getApprovedAt() == null
                && "rejected".equals(existing.getPaymentStatus());
        if (existing != null && !retryable && existing.getExternalPaymentId() != null
                && !existing.getExternalPaymentId().equals(remotePayment.id())) {
            throw new PagoException("La factura recurrente cambió de payment asociado.");
        }
        if (existing != null && (!Objects.equals(existing.getSuscripcion().getId(), link.getSuscripcion().getId())
                || (existing.getProviderLink() != null
                    && !Objects.equals(existing.getProviderLink().getId(), link.getId())))) {
            throw new PagoException("La factura recurrente no coincide con el vínculo local.");
        }
        if (evidence != null) {
            requireEvidenceBinding(dataId, response, link, evidence, now);
        }
        if (existing != null && !shouldReplacePaymentSnapshot(
                existing, remotePayment.status(), remotePayment.statusDetail(), incomingStateUpdatedAt)) {
            log.info("Actualización MP antigua de la factura {} ignorada.", dataId);
            return;
        }

        SubscriptionPayment payment = existing == null
                ? SubscriptionPayment.builder()
                        .suscripcion(link.getSuscripcion())
                        .provider(PROVIDER)
                        .externalAuthorizedPaymentId(dataId)
                        .createdAt(now)
                        .build()
                : existing;

        // Read before the snapshot is overwritten: a retried charge reuses its invoice row.
        String previousStatus = existing == null ? null : existing.getPaymentStatus();
        boolean alreadyApproved = existing != null && existing.getApprovedAt() != null;
        payment.setExternalPaymentId(remotePayment.id());
        payment.setAmount(response.transactionAmount());
        payment.setCurrency(response.currencyId().toUpperCase(Locale.ROOT));
        payment.setInvoiceStatus(normalize(response.status()));
        payment.setPaymentStatus(normalize(remotePayment.status()));
        payment.setStatusDetail(normalize(remotePayment.statusDetail()));
        payment.setSummarized(normalize(response.summarized()));
        payment.setRetryAttempt(response.retryAttempt());
        payment.setDebitAt(toInstant(response.debitDate()));
        payment.setProviderCreatedAt(toInstant(response.dateCreated()));
        payment.setProviderModifiedAt(incomingStateUpdatedAt);
        payment.setUpdatedAt(now);
        boolean eligible = SubscriptionEntitlementPolicy.isCurrentBinding(link.getSuscripcion(), link)
                && isOperational(link.getSuscripcion()) && !closureEffects.blocksRenewal(link.getId());
        if (eligible && evidence != null && payment.getApprovedAt() == null) {
            payment.setProviderLink(link);
            payment.setApprovedAt(evidence.approvedAt());
        }
        paymentRepository.save(payment);
        if (eligible && evidence != null && payment.getApprovedAt() != null) {
            extendPaidTerm(link.getSuscripcion(), link, payment.getApprovedAt());
        }

        if (!link.isCurrent()) {
            endRefundedTerm(link, payment);
            log.info("Factura MP de un vínculo histórico persistida sin modificar la suscripción vigente.");
            return;
        }

        Suscripcion suscripcion = link.getSuscripcion();
        String paymentStatus = payment.getPaymentStatus();
        String statusDetail = payment.getStatusDetail();
        boolean currentCharge = false;
        if (isEntitlementPaymentStatus(paymentStatus, statusDetail)) {
            Instant billingAt = paymentBillingAt(response, now);
            if (isCurrentOrNewerPayment(suscripcion, dataId, billingAt)) {
                currentCharge = true;
                var duplicated = chargeLeftAfterRefund(suscripcion, payment, billingAt);
                suscripcion.setMpLastPaymentAt(billingAt);
                suscripcion.setMpLastAuthorizedPaymentId(dataId);
                duplicated.ifPresent(charge -> keepAsLatest(suscripcion, charge));
                if (isOperational(suscripcion) && !closureEffects.blocksRenewal(link.getId())) {
                    applyPaymentEntitlement(suscripcion, link, duplicated.orElse(payment));
                }
            } else {
                log.info("Factura MP histórica {} persistida sin revertir el estado vigente.", dataId);
            }
        }
        if (eligible && evidence != null && !alreadyApproved && payment.getApprovedAt() != null) {
            emails.paymentApproved(suscripcion, link, dataId, previousStatus, payment.getAmount(),
                    payment.getCurrency(), payment.getApprovedAt());
        }
        if (eligible && currentCharge && "rejected".equals(paymentStatus) && !"rejected".equals(previousStatus)
                && !renewalStoppedLocally(link)) {
            boolean keepsPro = suscripcion.getEstado() == EstadoSuscripcion.ACTIVA
                    && suscripcion.getPlan() == PlanType.PRO && hasPaidAccess(suscripcion, link);
            emails.chargeRejected(suscripcion, dataId, payment.getAmount(), payment.getCurrency(),
                    incomingStateUpdatedAt, keepsPro ? SubscriptionEntitlementPolicy.accessUntil(
                            SubscriptionEntitlementPolicy.paidThrough(suscripcion, link), link) : null);
        }
        suscripcionRepository.save(suscripcion);
    }

    @Transactional(readOnly = true)
    public List<String> reconciliationCandidates(int batchSize) {
        return linkRepository.findMercadoPagoReconciliationCandidates(
                PageRequest.of(0, Math.max(1, batchSize)));
    }

    @Transactional
    public void markReconciliationStarted(String externalSubscriptionId) {
        SubscriptionProviderLink link = requiredLink(externalSubscriptionId);
        link.setLastReconciledAt(clock.instant());
        link.setLastReconciliationStatus("PROCESSING");
        link.setLastReconciliationError(null);
        linkRepository.save(link);
    }

    @Transactional
    public void markReconciliationSucceeded(String externalSubscriptionId) {
        SubscriptionProviderLink link = requiredLink(externalSubscriptionId);
        link.setLastReconciledAt(clock.instant());
        link.setLastReconciliationStatus("SUCCEEDED");
        link.setLastReconciliationError(null);
        linkRepository.save(link);
    }

    @Transactional
    public void markReconciliationFailed(String externalSubscriptionId, Throwable failure) {
        SubscriptionProviderLink link = requiredLink(externalSubscriptionId);
        link.setLastReconciledAt(clock.instant());
        link.setLastReconciliationStatus("FAILED");
        link.setLastReconciliationError(sanitize(failure == null ? null : failure.getMessage()));
        linkRepository.save(link);
    }

    @Transactional(readOnly = true)
    public CancellationState cancellationState(Long tallerId) {
        Suscripcion subscription = suscripcionRepository.findByTallerId(tallerId)
                .orElseThrow(() -> new ResourceNotFoundException("El taller no tiene una suscripción asociada."));
        var link = linkRepository.findFirstBySuscripcionIdAndCurrentTrueOrderByIdDesc(subscription.getId()).orElse(null);
        if (link == null) {
            return new CancellationState(subscription.getId(), null, subscription.getMpPreapprovalId(),
                    subscription.getMpExternalReference(), false);
        }
        if (!link.isCurrent() || !PROVIDER.equals(link.getProvider())
                || !Objects.equals(subscription.getId(), link.getSuscripcion().getId())
                || !Objects.equals(subscription.getMpPreapprovalId(), link.getExternalSubscriptionId())
                || !Objects.equals(subscription.getMpExternalReference(), link.getExternalReference())) {
            throw changedLink();
        }
        return new CancellationState(subscription.getId(), link.getId(), link.getExternalSubscriptionId(),
                link.getExternalReference(), link.getCancellationConfirmedAt() != null);
    }

    /**
     * Present while the last month was given back in full and Mercado Pago would still charge the next one. It is read
     * from what is stored, so a cancellation that failed is found again. A new contract starts without a last payment.
     */
    @Transactional(readOnly = true)
    public Optional<CancellationState> renewalToStopAfterRefund(Long tallerId) {
        Suscripcion subscription = suscripcionRepository.findByTallerId(tallerId).orElse(null);
        if (subscription == null || subscription.getMpLastAuthorizedPaymentId() == null
                || !isOperational(subscription)) return Optional.empty();
        boolean refunded = paymentRepository.findByProviderAndExternalAuthorizedPaymentId(
                        PROVIDER, subscription.getMpLastAuthorizedPaymentId())
                .filter(payment -> "refunded".equals(payment.getPaymentStatus())).isPresent();
        if (!refunded) return Optional.empty();
        // A closed account stops its renewal on its own path.
        return linkRepository.findFirstBySuscripcionIdAndCurrentTrueOrderByIdDesc(subscription.getId())
                .filter(link -> link.getExternalSubscriptionId() != null && !renewalStoppedLocally(link)
                        && !closureEffects.blocksRenewal(link.getId()))
                .map(link -> cancellationState(tallerId));
    }

    /** Called only after a bound provider confirmation, or when no remote subscription exists. */
    @Transactional
    public void applyLocalCancellation(Long tallerId, CancellationState captured) {
        Suscripcion subscription = suscripcionRepository.findByTallerIdForUpdate(tallerId)
                .orElseThrow(() -> new ResourceNotFoundException("El taller no tiene una suscripción asociada."));
        if (captured == null || !Objects.equals(captured.subscriptionId(), subscription.getId())) {
            throw changedLink();
        }
        var current = linkRepository.findFirstBySuscripcionIdAndCurrentTrueOrderByIdDesc(subscription.getId()).orElse(null);
        if (!Objects.equals(captured.linkId(), current == null ? null : current.getId())) {
            throw changedLink();
        }
        if (current != null) {
            current = linkRepository.findByIdForUpdate(current.getId()).orElseThrow(MercadoPagoSubscriptionStateService::changedLink);
            if (!current.isCurrent() || !Objects.equals(captured.preapprovalId(), current.getExternalSubscriptionId())
                    || !Objects.equals(captured.externalReference(), current.getExternalReference())
                    || !Objects.equals(subscription.getMpPreapprovalId(), captured.preapprovalId())
                    || !Objects.equals(subscription.getMpExternalReference(), captured.externalReference())) {
                throw changedLink();
            }
            if (isOperational(subscription) && !closureEffects.blocksRenewal(current.getId())) {
                if (captured.preapprovalId() != null && !captured.preapprovalId().isBlank()) {
                    boolean wasRenewing = isRenewing(current);
                    boolean confirmedNow = confirmCancellation(current, clock.instant());
                    retainPaidAccessOrDowngrade(subscription, current);
                    if (confirmedNow && wasRenewing) noticeCancellation(subscription, current);
                } else {
                    retainPaidAccessOrDowngrade(subscription, current);
                }
            } else {
                // Existing closed-workshop provider cancellation remains admissible, without new metadata.
                downgradeToFree(subscription);
            }
            current.setStatus("canceled");
            current.setUpdatedAt(clock.instant());
            linkRepository.save(current);
        } else {
            if (captured.preapprovalId() != null && !captured.preapprovalId().isBlank()) {
                throw changedLink();
            }
            downgradeToFree(subscription);
        }
        subscription.setMpStatus("canceled");
        subscription.setProximoCobro(null);
        subscription.setMpNextPaymentAt(null);
        suscripcionRepository.save(subscription);
    }

    private boolean isOperational(Suscripcion subscription) {
        return SubscriptionEntitlementPolicy.isOperational(subscription);
    }

    /** True only the first time. */
    private boolean confirmCancellation(SubscriptionProviderLink link, Instant now) {
        if (link.getCancellationConfirmedAt() != null) return false;
        link.setCancellationConfirmedAt(now);
        linkRepository.save(link);
        return true;
    }

    /** Only while the paid month runs: a cancellation during the margin ends access, nothing to announce. */
    private void noticeCancellation(Suscripcion subscription, SubscriptionProviderLink link) {
        if (subscription.getPlan() == PlanType.PRO && subscription.getEstado() == EstadoSuscripcion.ACTIVA
                && hasUnexpiredPaidTerm(subscription, link)) {
            emails.renewalCancelled(subscription, link.getId(),
                    SubscriptionEntitlementPolicy.paidThrough(subscription, link));
        }
    }

    /** False for a checkout nobody confirmed: dropping it cancels no renewal. */
    private boolean isRenewing(SubscriptionProviderLink link) {
        String status = normalize(link.getStatus());
        return !"creating".equals(status) && !"retryable".equals(status) && !"pending".equals(status);
    }

    private boolean hasUnexpiredPaidTerm(Suscripcion subscription, SubscriptionProviderLink link) {
        Instant deadline = SubscriptionEntitlementPolicy.paidThrough(subscription, link);
        return deadline != null && clock.instant().isBefore(deadline);
    }

    /** Paid term plus, while the renewal is not cancelled, the margin. */
    private boolean hasPaidAccess(Suscripcion subscription, SubscriptionProviderLink link) {
        Instant paidThrough = SubscriptionEntitlementPolicy.paidThrough(subscription, link);
        return paidThrough != null
                && clock.instant().isBefore(SubscriptionEntitlementPolicy.accessUntil(paidThrough, link));
    }

    /** A rejected charge does not remove access that is still granted; it never reopens removed access. */
    private boolean rejectionKeepsAccess(Suscripcion subscription, SubscriptionProviderLink link,
                                         SubscriptionPayment payment) {
        return "rejected".equals(payment.getPaymentStatus()) && subscription.getPlan() == PlanType.PRO
                && subscription.getEstado() == EstadoSuscripcion.ACTIVA && hasPaidAccess(subscription, link);
    }

    private void retainPaidAccessOrDowngrade(Suscripcion subscription, SubscriptionProviderLink link) {
        if (!hasUnexpiredPaidTerm(subscription, link)
                || subscription.getPlan() != PlanType.PRO || subscription.getEstado() != EstadoSuscripcion.ACTIVA) {
            downgradeToFree(subscription);
        }
        subscription.setProximoCobro(null);
        subscription.setMpNextPaymentAt(null);
    }

    private void extendPaidTerm(Suscripcion subscription, SubscriptionProviderLink link, Instant approvedAt) {
        Instant previous = SubscriptionEntitlementPolicy.paidThrough(subscription, link);
        // The first charge of a renewal started again adds its month to the days still left, whatever its hour.
        Instant from = SubscriptionEntitlementPolicy.carriesPaidTerm(subscription, link) && previous.isAfter(approvedAt)
                ? previous : approvedAt;
        Instant deadline = from.atZone(ZoneOffset.UTC).plusMonths(1).toInstant();
        if (previous == null || deadline.isAfter(previous)) {
            subscription.setProPaidProviderLink(link);
            subscription.setProPaidThrough(deadline);
        }
    }

    private void requireEvidenceBinding(String invoiceId, MercadoPagoAuthorizedPaymentResponse invoice,
                                        SubscriptionProviderLink link, ApprovedPaymentEvidence evidence, Instant now) {
        if (!Objects.equals(invoiceId, evidence.invoiceId())
                || !Objects.equals(link.getExternalSubscriptionId(), evidence.preapprovalId())
                || !Objects.equals(link.getExternalReference(), evidence.externalReference())
                || !Objects.equals(invoice.payment().id(), evidence.paymentId())
                || evidence.approvedAt() == null || evidence.approvedAt().isAfter(now)
                || evidence.amount() == null || invoice.transactionAmount().compareTo(evidence.amount()) != 0
                || !invoice.currencyId().equalsIgnoreCase(evidence.currency())
                || !"approved".equals(invoice.payment().status())) {
            throw new PagoException("La aprobación verificada no coincide con la factura recurrente.");
        }
    }

    private void activatePro(Suscripcion suscripcion) {
        suscripcion.setPlan(PlanType.PRO);
        suscripcion.setEstado(EstadoSuscripcion.ACTIVA);
        if (suscripcion.getFechaInicio() == null) {
            suscripcion.setFechaInicio(calendar.hoy());
        }
    }

    /**
     * Un preapproval puede seguir autorizado, o en pausa, mientras la última factura está en mora o devuelta.
     * En ese caso el estado contractual se conserva, pero no se reabre el entitlement.
     */
    private void applyPaidAccess(Suscripcion subscription, SubscriptionProviderLink link) {
        String latestId = subscription.getMpLastAuthorizedPaymentId();
        SubscriptionPayment latest = latestId == null ? null
                : paymentRepository.findByProviderAndExternalAuthorizedPaymentId(PROVIDER, latestId).orElse(null);
        if (hasPaidAccess(subscription, link) && latest != null && latest.getApprovedAt() != null
                && isSuccessfulPaymentStatus(latest.getPaymentStatus(), latest.getStatusDetail())) {
            activatePro(subscription);
        } else if (latest == null || !rejectionKeepsAccess(subscription, link, latest)) {
            closePreviouslyGrantedPro(subscription);
        }
    }

    private void applyPaymentEntitlement(Suscripcion subscription, SubscriptionProviderLink link,
                                         SubscriptionPayment payment) {
        String status = link.getCancellationConfirmedAt() == null ? normalize(link.getStatus()) : "canceled";
        switch (status == null ? "unknown" : status) {
            case "authorized", "paused", "canceled", "cancelled" -> {
                if (payment.getApprovedAt() != null && hasPaidAccess(subscription, link)
                        && isSuccessfulPaymentStatus(payment.getPaymentStatus(), payment.getStatusDetail())) {
                    activatePro(subscription);
                } else if (rejectionKeepsAccess(subscription, link, payment)) {
                    // The date ends it: Mercado Pago retries the charge.
                } else if (isCanceledStatus(status)) {
                    downgradeToFree(subscription);
                } else {
                    closePreviouslyGrantedPro(subscription);
                }
            }
            default -> {
                // Pending/creating/unknown remains observation-only.
            }
        }
        if (link.getCancellationConfirmedAt() != null) {
            subscription.setMpStatus("canceled");
            subscription.setMpNextPaymentAt(null);
            subscription.setProximoCobro(null);
        }
    }

    private void downgradeToFree(Suscripcion suscripcion) {
        // Whoever never had a paid PRO keeps what they have: a trial does not end because a checkout was dropped.
        if (suscripcion.getPlan() != PlanType.FREE) {
            suscripcion.setPlan(PlanType.FREE);
            suscripcion.setEstado(EstadoSuscripcion.ACTIVA);
        }
        suscripcion.setProximoCobro(null);
        suscripcion.setMpNextPaymentAt(null);
    }

    /** The new subscription cannot take away days paid with the previous one. */
    private void closeUnlessPaidBefore(Suscripcion subscription, SubscriptionProviderLink link) {
        if (SubscriptionEntitlementPolicy.carriesPaidTerm(subscription, link)
                && hasUnexpiredPaidTerm(subscription, link)) return;
        closePreviouslyGrantedPro(subscription);
    }

    /** The paid days still belong to this previous subscription: giving that money back ends them. */
    private void endRefundedTerm(SubscriptionProviderLink link, SubscriptionPayment payment) {
        Suscripcion subscription = link.getSuscripcion();
        var paidLink = subscription.getProPaidProviderLink();
        if (paidLink == null || !Objects.equals(paidLink.getId(), link.getId())
                || !Objects.equals(subscription.getMpLastAuthorizedPaymentId(), payment.getExternalAuthorizedPaymentId())
                || "rejected".equals(payment.getPaymentStatus())
                || !isBlockingPaymentStatus(payment.getPaymentStatus(), payment.getStatusDetail())
                || !isOperational(subscription) || subscription.getPlan() != PlanType.PRO) return;
        var duplicated = chargeLeftAfterRefund(subscription, payment, subscription.getMpLastPaymentAt());
        if (duplicated.isPresent()) {
            keepAsLatest(subscription, duplicated.get());
            suscripcionRepository.save(subscription);
            return;
        }
        subscription.setPlan(PlanType.FREE);
        subscription.setEstado(EstadoSuscripcion.ACTIVA);
        suscripcionRepository.save(subscription);
    }

    /** Giving back a duplicated charge leaves the month paid with the other one. */
    private Optional<SubscriptionPayment> chargeLeftAfterRefund(Suscripcion subscription, SubscriptionPayment returned,
                                                                Instant billingAt) {
        if (returned.getId() == null || "rejected".equals(returned.getPaymentStatus())
                || !isBlockingPaymentStatus(returned.getPaymentStatus(), returned.getStatusDetail())) {
            return Optional.empty();
        }
        Instant charged = returned.getApprovedAt() == null ? billingAt : returned.getApprovedAt();
        if (charged == null) return Optional.empty();
        return paymentRepository.findOtherChargesApprovedBetween(subscription.getId(), returned.getId(),
                        charged.minus(SAME_MONTH), charged.plus(SAME_MONTH)).stream()
                .filter(charge -> isSuccessfulPaymentStatus(charge.getPaymentStatus(), charge.getStatusDetail()))
                .findFirst();
    }

    private void keepAsLatest(Suscripcion subscription, SubscriptionPayment charge) {
        subscription.setMpLastPaymentAt(charge.getDebitAt() == null ? charge.getApprovedAt() : charge.getDebitAt());
        subscription.setMpLastAuthorizedPaymentId(charge.getExternalAuthorizedPaymentId());
    }

    /** Only a workshop that had PRO can lose it: a rejected first payment, or a pause before it, changes nothing. */
    private void closePreviouslyGrantedPro(Suscripcion suscripcion) {
        if (suscripcion.getPlan() == PlanType.PRO) {
            suscripcion.setEstado(EstadoSuscripcion.VENCIDA);
        }
    }

    private Instant toInstant(java.time.OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private boolean isEntitlementPaymentStatus(String status, String statusDetail) {
        return isSuccessfulPaymentStatus(status, statusDetail)
                || isBlockingPaymentStatus(status, statusDetail);
    }

    private boolean isSuccessfulPaymentStatus(String status, String statusDetail) {
        return "approved".equals(status)
                || ("charged_back".equals(status) && "reimbursed".equals(statusDetail));
    }

    private boolean isBlockingPaymentStatus(String status, String statusDetail) {
        return status != null && switch (status) {
            case "rejected", "cancelled", "canceled", "refunded", "partially_refunded" -> true;
            case "charged_back" -> !"reimbursed".equals(statusDetail);
            default -> false;
        };
    }

    private boolean renewalStoppedLocally(SubscriptionProviderLink link) {
        return link.getCancellationConfirmedAt() != null || isCanceledStatus(normalize(link.getStatus()));
    }

    private boolean isCanceledStatus(String status) {
        return "canceled".equals(status) || "cancelled".equals(status);
    }

    private Instant paymentBillingAt(
            MercadoPagoAuthorizedPaymentResponse response,
            Instant fallback) {
        if (response.debitDate() != null) {
            return response.debitDate().toInstant();
        }
        if (response.dateCreated() != null) {
            return response.dateCreated().toInstant();
        }
        return fallback;
    }

    private Instant paymentStateUpdatedAt(
            MercadoPagoAuthorizedPaymentResponse response,
            Instant fallback) {
        if (response.lastModified() != null) {
            return response.lastModified().toInstant();
        }
        if (response.dateCreated() != null) {
            return response.dateCreated().toInstant();
        }
        if (response.debitDate() != null) {
            return response.debitDate().toInstant();
        }
        return fallback;
    }

    private boolean shouldReplacePaymentSnapshot(
            SubscriptionPayment existing,
            String incomingStatus,
            String incomingStatusDetail,
            Instant incomingStateUpdatedAt) {
        Instant persistedStateUpdatedAt = existing.getProviderModifiedAt();
        if (persistedStateUpdatedAt == null) {
            return true;
        }
        int chronology = incomingStateUpdatedAt.compareTo(persistedStateUpdatedAt);
        if (chronology != 0) {
            return chronology > 0;
        }
        return paymentRiskRank(normalize(incomingStatus), normalize(incomingStatusDetail))
                >= paymentRiskRank(existing.getPaymentStatus(), existing.getStatusDetail());
    }

    private int paymentRiskRank(String status, String statusDetail) {
        if (isBlockingPaymentStatus(status, statusDetail)) {
            return 2;
        }
        return isSuccessfulPaymentStatus(status, statusDetail) ? 0 : 1;
    }

    private boolean isCurrentOrNewerPayment(
            Suscripcion suscripcion,
            String paymentId,
            Instant effectiveAt) {
        Instant last = suscripcion.getMpLastPaymentAt();
        return last == null
                || effectiveAt.isAfter(last)
                || (effectiveAt.equals(last)
                    && paymentId.equals(suscripcion.getMpLastAuthorizedPaymentId()));
    }

    private SubscriptionProviderLink requiredLink(String externalSubscriptionId) {
        return lockLink(context(readLink(externalSubscriptionId)));
    }

    private SubscriptionProviderLink readLink(String externalSubscriptionId) {
        return linkRepository.findFirstByProviderAndExternalSubscriptionId(PROVIDER, externalSubscriptionId)
                .orElseThrow(() -> new ResourceNotFoundException("No existe un vínculo local para la suscripción informada."));
    }

    private PaymentContext context(SubscriptionProviderLink link) {
        var subscription = link.getSuscripcion();
        return new PaymentContext(subscription.getTaller().getId(), subscription.getId(), link.getId(),
                link.getExternalSubscriptionId(), link.getExternalReference(), price(link));
    }

    private ContractedPrice price(SubscriptionProviderLink link) {
        return ContractedPrice.of(link, properties);
    }

    /** What Mercado Pago confirms is what counts, whether we asked for the change or it was made in its panel. */
    private void noteRegularPrice(Suscripcion subscription, SubscriptionProviderLink link,
                                  MercadoPagoPreapprovalResponse response, Instant now) {
        if (link.getRegularAmount() == null || link.getRegularPriceSince() != null
                || link.getRegularAmount().compareTo(response.autoRecurring().transactionAmount()) != 0) return;
        link.setRegularPriceSince(now);
        linkRepository.save(link);
        if (!renewalStoppedLocally(link)) {
            emails.priceChanging(subscription, link.getId(), link.getRegularAmount(), link.getCurrency());
        }
    }

    /** Present once every founder month is paid and Mercado Pago still has the founder amount. */
    @Transactional(readOnly = true)
    public Optional<PriceChange> duePriceChange(String externalSubscriptionId) {
        var link = readLink(externalSubscriptionId);
        var subscription = link.getSuscripcion();
        if (link.getRegularAmount() == null || link.getRegularPriceSince() != null || !link.isCurrent()
                // Mercado Pago refuses to change a paused one; it is retried when it is authorized again.
                || !"authorized".equals(normalize(link.getStatus())) || !isOperational(subscription)
                || closureEffects.blocksRenewal(link.getId())
                || paymentRepository.countPromotionalMonthsPaid(subscription.getId()) < link.getPromoMonths()) {
            return Optional.empty();
        }
        return Optional.of(new PriceChange(link.getExternalReference(), link.getRegularAmount()));
    }

    private SubscriptionProviderLink lockLink(PaymentContext captured) {
        var subscription = suscripcionRepository.findByTallerIdForUpdate(captured.tallerId())
                .orElseThrow(MercadoPagoSubscriptionStateService::changedLink);
        var link = linkRepository.findByIdForUpdate(captured.linkId())
                .orElseThrow(MercadoPagoSubscriptionStateService::changedLink);
        if (!Objects.equals(subscription.getId(), captured.subscriptionId())
                || !Objects.equals(subscription.getId(), link.getSuscripcion().getId())
                || !PROVIDER.equals(link.getProvider())
                || !Objects.equals(captured.preapprovalId(), link.getExternalSubscriptionId())
                || !Objects.equals(captured.externalReference(), link.getExternalReference())) {
            throw changedLink();
        }
        return link;
    }

    private static ConflictException changedLink() {
        return new ConflictException("El vínculo de la suscripción cambió. Consulte su estado antes de reintentar.");
    }

    private String sanitize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String sanitized = value.replaceAll("[\\r\\n\\t]+", " ").trim();
        return sanitized.length() <= 500 ? sanitized : sanitized.substring(0, 500);
    }

    private String normalize(String value) {
        return value == null ? null : value.trim().toLowerCase(Locale.ROOT);
    }

    public record PriceChange(String externalReference, BigDecimal regularAmount) { }

    public record PaymentContext(Long tallerId, Long subscriptionId, Long linkId,
                                 String preapprovalId, String externalReference, ContractedPrice price) {
        @Override public String toString() { return "PaymentContext[redacted]"; }
    }

    public record CancellationState(Long subscriptionId, Long linkId, String preapprovalId,
                                    String externalReference, boolean alreadyCanceled) {
        public CancellationState(String preapprovalId, boolean alreadyCanceled) {
            this(null, null, preapprovalId, null, alreadyCanceled);
        }
        @Override public String toString() { return "CancellationState[redacted]"; }
    }
}
