package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureEffects;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.PagoException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.*;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.*;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.*;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MercadoPagoPaidPeriodStateTest {
    private static final Instant APPROVED = Instant.parse("2026-10-08T12:00:00Z");
    private static final Instant EXPIRY = Instant.parse("2026-11-08T12:00:00Z");
    private static final OffsetDateTime BILLING = OffsetDateTime.parse("2026-10-05T12:00:00Z");
    private static final ContractedPrice PRICE = ContractedPrice.regular(new BigDecimal("24900.00"), "ARS");
    private final MutableClock clock = new MutableClock(APPROVED.plusSeconds(300));
    private final SubscriptionProviderLinkRepository links = mock(SubscriptionProviderLinkRepository.class);
    private final SubscriptionPaymentRepository payments = mock(SubscriptionPaymentRepository.class);
    private final SuscripcionRepository subscriptions = mock(SuscripcionRepository.class);
    private final WorkshopClosureEffects closure = mock(WorkshopClosureEffects.class);
    private final com.leonardorozza.mvgrreparacionesbackend.service.notification.SubscriptionEmailCapture emails =
            mock(com.leonardorozza.mvgrreparacionesbackend.service.notification.SubscriptionEmailCapture.class);
    private final Map<String, SubscriptionPayment> ledger = new HashMap<>();
    private Suscripcion subscription;
    private SubscriptionProviderLink link;
    private MercadoPagoSubscriptionStateService state;
    private MercadoPagoApprovedPaymentEvidenceClient evidence;

    @BeforeEach
    void setup() {
        var properties = new MercadoPagoProperties();
        properties.setAmount(new BigDecimal("24900.00")); properties.setCurrency("ARS");
        properties.setCollectorId(1L); properties.setApplicationId(2L);
        var validator = new MercadoPagoResponseValidator(properties);
        evidence = new MercadoPagoApprovedPaymentEvidenceClient(properties, null, validator, clock);
        state = new MercadoPagoSubscriptionStateService(links, payments, subscriptions, validator, clock, closure, new com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar(clock, "America/Argentina/Buenos_Aires", java.time.ZoneOffset.UTC), emails, properties);
        subscription = Suscripcion.builder().id(5L).taller(Taller.builder().id(7L).build())
                .plan(PlanType.FREE).estado(EstadoSuscripcion.ACTIVA)
                .mpPreapprovalId("pre-1").mpExternalReference("ref-1").mpStatus("authorized").build();
        link = SubscriptionProviderLink.builder().id(11L).suscripcion(subscription).provider("MERCADO_PAGO")
                .externalSubscriptionId("pre-1").externalReference("ref-1").status("authorized").current(true).build();
        when(links.findFirstByProviderAndExternalSubscriptionId("MERCADO_PAGO", "pre-1"))
                .thenReturn(Optional.of(link));
        when(links.findFirstByProviderAndExternalReference("MERCADO_PAGO", "ref-1"))
                .thenReturn(Optional.of(link));
        when(links.findFirstBySuscripcionIdAndCurrentTrueOrderByIdDesc(5L)).thenReturn(Optional.of(link));
        when(links.findByIdForUpdate(11L)).thenReturn(Optional.of(link));
        when(subscriptions.findByTallerId(7L)).thenReturn(Optional.of(subscription));
        when(subscriptions.findByTallerIdForUpdate(7L)).thenReturn(Optional.of(subscription));
        when(payments.findByProviderAndExternalAuthorizedPaymentIdForUpdate(eq("MERCADO_PAGO"), anyString()))
                .thenAnswer(i -> Optional.ofNullable(ledger.get(i.getArgument(1))));
        when(payments.findByProviderAndExternalAuthorizedPaymentId(eq("MERCADO_PAGO"), anyString()))
                .thenAnswer(i -> Optional.ofNullable(ledger.get(i.getArgument(1))));
        when(payments.save(any())).thenAnswer(i -> {
            SubscriptionPayment payment = i.getArgument(0);
            ledger.put(payment.getExternalAuthorizedPaymentId(), payment); return payment;
        });
    }

    @Test void authorizedWithoutActualApprovalNeverCreatesPaidAccess() {
        state.applyPreapproval("pre-1", preapproval("authorized"));
        assertThat(subscription.getPlan()).isEqualTo(PlanType.FREE);
        assertThat(subscription.getProPaidThrough()).isNull();
        state.applyAuthorizedPayment("invoice-1", invoice("invoice-1", "approved", "accredited"));
        assertThat(subscription.getPlan()).isEqualTo(PlanType.FREE);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
        assertThat(ledger.get("invoice-1").getApprovedAt()).isNull();
    }

    @Test void actualApprovalNotScheduledDebitDefinesTheCalendarMonth() {
        approve("invoice-1", APPROVED);
        assertThat(subscription.getProPaidThrough()).isEqualTo(EXPIRY);
        assertThat(subscription.getProPaidProviderLink()).isSameAs(link);
        assertThat(ledger.get("invoice-1").getApprovedAt()).isEqualTo(APPROVED);
        assertThat(ledger.get("invoice-1").getProviderLink()).isSameAs(link);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
        var order = inOrder(subscriptions, links, payments);
        order.verify(subscriptions).findByTallerIdForUpdate(7L);
        order.verify(links).findByIdForUpdate(11L);
        order.verify(payments).findByProviderAndExternalAuthorizedPaymentIdForUpdate("MERCADO_PAGO", "invoice-1");
    }

    @ParameterizedTest
    @CsvSource({
            "2026-01-31T23:30:00Z,2026-02-28T23:30:00Z",
            "2024-01-31T23:30:00Z,2024-02-29T23:30:00Z",
            "2026-03-31T00:30:00Z,2026-04-30T00:30:00Z"
    })
    void calendarMonthUsesUtcMonthEndAndLeapYearRules(String approval, String expectedDeadline) {
        Instant anchor = Instant.parse(approval);
        clock.now = anchor.plusSeconds(1);
        approve("invoice-1", anchor);
        assertThat(subscription.getProPaidThrough()).isEqualTo(Instant.parse(expectedDeadline));
    }

    @Test void projectionIdentityDriftCannotCachePaidEvidenceOnAClaimedCurrentLink() {
        subscription.setMpPreapprovalId("replacement-projection");
        approve("invoice-1", APPROVED);
        assertThat(ledger.get("invoice-1").getApprovedAt()).isNull();
        assertThat(subscription.getProPaidThrough()).isNull();
    }

    @Test void checkoutWithoutRemoteAcknowledgementCanBeCanceledLocally() {
        link.setExternalSubscriptionId(null); link.setStatus("creating");
        subscription.setMpPreapprovalId(null); subscription.setMpStatus("creating");
        var captured = state.cancellationState(7L);
        assertThat(captured.preapprovalId()).isNull();
        state.applyLocalCancellation(7L, captured);
        assertThat(link.getCancellationConfirmedAt()).isNull();
        assertThat(link.getStatus()).isEqualTo("canceled");
        assertThat(subscription.getPlan()).isEqualTo(PlanType.FREE);
        assertThat(state.cancellationState(7L).alreadyCanceled()).isFalse();
        state.applyPreapproval("pre-1", preapproval("authorized"));
        assertThat(link.getExternalSubscriptionId()).isEqualTo("pre-1");
        assertThat(link.getStatus()).isEqualTo("canceled");
        assertThat(link.getCancellationConfirmedAt()).isNull();
        assertThat(subscription.getMpNextPaymentAt()).isNull();
        approve("invoice-1", APPROVED);
        assertThat(subscription.getPlan()).isEqualTo(PlanType.PRO);
        assertThat(subscription.getProPaidThrough()).isEqualTo(EXPIRY);
        assertThat(link.getCancellationConfirmedAt()).isNull();
        assertThat(link.getStatus()).isEqualTo("canceled");
        state.applyPreapproval("pre-1", preapproval("canceled"));
        assertThat(link.getCancellationConfirmedAt()).isEqualTo(clock.instant());
    }

    @Test void olderApprovedReplayCannotOverwriteARefundOrEstablishANewAnchor() {
        observe("invoice-1", "refunded", "refunded");
        clock.now = clock.now.minusSeconds(1);
        approve("invoice-1", APPROVED);
        assertThat(ledger.get("invoice-1").getPaymentStatus()).isEqualTo("refunded");
        assertThat(ledger.get("invoice-1").getApprovedAt()).isNull();
        assertThat(subscription.getProPaidThrough()).isNull();
        assertThat(subscription.getPlan()).isEqualTo(PlanType.FREE);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
    }

    @Test void confirmedCancellationPreservesPaidAccessAndItsDeadline() {
        approve("invoice-1", APPROVED);
        subscription.setMpNextPaymentAt(EXPIRY); subscription.setProximoCobro(LocalDate.of(2026, 11, 8));
        var captured = state.cancellationState(7L);
        state.applyLocalCancellation(7L, captured);
        Instant confirmation = link.getCancellationConfirmedAt();
        clock.now = clock.now.plusSeconds(30);
        state.applyLocalCancellation(7L, state.cancellationState(7L));
        assertThat(link.getCancellationConfirmedAt()).isEqualTo(confirmation);
        assertThat(subscription.getProPaidThrough()).isEqualTo(EXPIRY);
        assertThat(subscription.getPlan()).isEqualTo(PlanType.PRO);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
        assertThat(subscription.getMpNextPaymentAt()).isNull();
        assertThat(subscription.getProximoCobro()).isNull();
    }

    @Test void delayedFirstActualApprovalCanEstablishPaidAccessWithoutRenewing() {
        state.applyLocalCancellation(7L, state.cancellationState(7L));
        Instant confirmation = link.getCancellationConfirmedAt();
        approve("invoice-1", APPROVED);
        assertThat(subscription.getProPaidThrough()).isEqualTo(EXPIRY);
        assertThat(subscription.getPlan()).isEqualTo(PlanType.PRO);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
        assertThat(link.getCancellationConfirmedAt()).isEqualTo(confirmation);
        assertThat(link.getStatus()).isEqualTo("canceled");
        assertThat(subscription.getMpNextPaymentAt()).isNull();
    }

    @Test void lateAuthorizationCannotClearTerminalCancellationOrReschedule() {
        approve("invoice-1", APPROVED);
        state.applyLocalCancellation(7L, state.cancellationState(7L));
        Instant confirmation = link.getCancellationConfirmedAt();
        state.applyPreapproval("pre-1", preapproval("authorized"));
        assertThat(link.getStatus()).isEqualTo("canceled");
        assertThat(link.getCancellationConfirmedAt()).isEqualTo(confirmation);
        assertThat(subscription.getMpStatus()).isEqualTo("canceled");
        assertThat(subscription.getMpNextPaymentAt()).isNull();
        assertThat(subscription.getProPaidThrough()).isEqualTo(EXPIRY);
    }

    @Test void updatedApprovalSnapshotCannotMoveTheFirstAcceptedAnchor() {
        approve("invoice-1", APPROVED);
        clock.now = clock.now.plus(Duration.ofDays(2));
        approve("invoice-1", APPROVED.plus(Duration.ofDays(1)));
        assertThat(ledger).hasSize(1);
        assertThat(ledger.get("invoice-1").getApprovedAt()).isEqualTo(APPROVED);
        assertThat(subscription.getProPaidThrough()).isEqualTo(EXPIRY);
    }

    @Test void aDifferentActualPaymentCannotReuseTheFirstApproval() {
        approve("invoice-1", APPROVED);
        var changed = invoice("invoice-1", "approved", "accredited", "other-payment");
        var verified = evidence.verify(changed, actual("other-payment", APPROVED),
                "invoice-1", "pre-1", "ref-1", PRICE);
        assertThatThrownBy(() -> state.applyAuthorizedPayment("invoice-1", changed,
                state.paymentContext("invoice-1", changed), verified)).isInstanceOf(PagoException.class);
        assertThat(ledger.get("invoice-1").getExternalPaymentId()).isEqualTo("payment-invoice-1");
        assertThat(ledger.get("invoice-1").getApprovedAt()).isEqualTo(APPROVED);
    }

    @Test void aRetriedChargeMayReplaceItsRejectedPayment() {
        observe("invoice-1", "rejected", "cc_rejected");
        clock.now = clock.now.plusSeconds(60);
        var retried = invoice("invoice-1", "approved", "accredited", "payment-retry");
        var verified = evidence.verify(retried, actual("payment-retry", APPROVED), "invoice-1", "pre-1", "ref-1", PRICE);
        state.applyAuthorizedPayment("invoice-1", retried, state.paymentContext("invoice-1", retried), verified);
        assertThat(ledger.get("invoice-1").getExternalPaymentId()).isEqualTo("payment-retry");
        assertThat(subscription.getPlan()).isEqualTo(PlanType.PRO);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
        assertThat(subscription.getProPaidThrough()).isEqualTo(EXPIRY);
    }

    @Test void distinctApprovedTermsUseTheirOwnCalendarMonthNotAnAccumulatedMonth() {
        approve("invoice-1", APPROVED);
        Instant secondApproval = APPROVED.plus(Duration.ofDays(12)); clock.now = secondApproval.plusSeconds(1);
        approve("invoice-2", secondApproval);
        assertThat(subscription.getProPaidThrough()).isEqualTo(Instant.parse("2026-11-20T12:00:00Z"));
    }

    @Test void favorableReversalCannotCreateANewPaidTerm() {
        observe("invoice-1", "charged_back", "reimbursed");
        assertThat(subscription.getProPaidThrough()).isNull();
        assertThat(ledger.get("invoice-1").getApprovedAt()).isNull();
        assertThat(subscription.getPlan()).isEqualTo(PlanType.FREE);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
    }

    @Test void favorableReversalRestoresOnlyTheExistingUnexpiredTerm() {
        approve("invoice-1", APPROVED);
        clock.now = clock.now.plusSeconds(1); observe("invoice-1", "charged_back", "in_process");
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.VENCIDA);
        clock.now = clock.now.plusSeconds(1); observe("invoice-1", "charged_back", "reimbursed");
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
        assertThat(subscription.getProPaidThrough()).isEqualTo(EXPIRY);
        clock.now = EXPIRY.plus(Duration.ofDays(3)); observe("invoice-1", "charged_back", "reimbursed");
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.VENCIDA);
        assertThat(subscription.getProPaidThrough()).isEqualTo(EXPIRY);
    }

    @Test void historicalAndClosureMarkedLinksRemainObservationOnly() {
        link.setCurrent(false); approve("invoice-1", APPROVED);
        assertThat(ledger.get("invoice-1").getApprovedAt()).isNull();
        assertThat(subscription.getProPaidThrough()).isNull();
        link.setCurrent(true); when(closure.blocksRenewal(11L)).thenReturn(true);
        approve("invoice-2", APPROVED);
        assertThat(ledger.get("invoice-2").getApprovedAt()).isNull();
        assertThat(subscription.getPlan()).isEqualTo(PlanType.FREE);
    }

    @ParameterizedTest
    @CsvSource({"RESTRINGIDO", "ABIERTO"})
    void closingKeepsThePaidDaysWhenItsRenewalIsCancelled(String closureState) {
        approve("invoice-1", APPROVED);
        subscription.getTaller().setCierreEstado(closureState);
        when(closure.blocksRenewal(11L)).thenReturn(true);
        state.applyPreapproval("pre-1", preapproval("canceled"));
        state.applyLocalCancellation(7L, state.cancellationState(7L));
        assertThat(subscription.getPlan()).isEqualTo(PlanType.PRO);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
    }

    @Test void restrictedObservationsCannotChangeNewPaidMetadata() {
        approve("invoice-1", APPROVED);
        subscription.getTaller().setCierreEstado("RESTRINGIDO");
        approve("invoice-2", APPROVED);
        state.applyPreapproval("pre-1", preapproval("canceled"));
        assertThat(ledger.get("invoice-2").getApprovedAt()).isNull();
        assertThat(ledger.get("invoice-2").getProviderLink()).isNull();
        assertThat(subscription.getProPaidThrough()).isEqualTo(EXPIRY);
        assertThat(link.getCancellationConfirmedAt()).isNull();
    }

    @Test void cancellationCompletionCannotMutateAReplacementLink() {
        var captured = state.cancellationState(7L);
        var replacement = SubscriptionProviderLink.builder().id(12L).suscripcion(subscription).build();
        when(links.findFirstBySuscripcionIdAndCurrentTrueOrderByIdDesc(5L)).thenReturn(Optional.of(replacement));
        assertThatThrownBy(() -> state.applyLocalCancellation(7L, captured)).isInstanceOf(ConflictException.class);
        assertThat(link.getCancellationConfirmedAt()).isNull();
        verify(links, never()).save(any());
    }

    @Test void foreignVerifiedFactsRejectBeforePersistingTheLedger() {
        var invoice = invoice("invoice-1", "approved", "accredited");
        var foreign = new MercadoPagoApprovedPaymentEvidenceClient.ApprovedPaymentEvidence(
                "invoice-1", "pre-other", "ref-1", "payment-invoice-1", APPROVED, new BigDecimal("24900.00"), "ARS");
        assertThatThrownBy(() -> state.applyAuthorizedPayment("invoice-1", invoice,
                state.paymentContext("invoice-1", invoice), foreign)).isInstanceOf(PagoException.class);
        verify(payments, never()).save(any());
    }

    @Test void rejectedRenewalKeepsProWhileThePaidTermRunsAndTheMarginLasts() {
        approve("invoice-1", APPROVED);
        clock.now = EXPIRY.minus(Duration.ofHours(1)); rejectRenewal("invoice-2");
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
        clock.now = EXPIRY.plus(Duration.ofDays(3)).minusNanos(1);
        state.applyPreapproval("pre-1", preapproval("authorized"));
        assertThat(subscription.getPlan()).isEqualTo(PlanType.PRO);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
        clock.now = EXPIRY.plus(Duration.ofDays(3));
        state.applyPreapproval("pre-1", preapproval("authorized"));
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.VENCIDA);
    }

    @Test void rejectedChargeWithoutAnyPaidTermGrantsNothing() {
        rejectRenewal("invoice-1");
        assertThat(subscription.getPlan()).isEqualTo(PlanType.FREE);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
        state.applyPreapproval("pre-1", preapproval("authorized"));
        assertThat(subscription.getPlan()).isEqualTo(PlanType.FREE);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
    }

    @Test void rejectedChargeCannotReopenAccessThatARefundRemoved() {
        approve("invoice-1", APPROVED);
        clock.now = clock.now.plusSeconds(1); observe("invoice-1", "refunded", "refunded");
        clock.now = EXPIRY.minusSeconds(60); rejectRenewal("invoice-2");
        state.applyPreapproval("pre-1", preapproval("authorized"));
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.VENCIDA);
    }

    @Test void cancellingWhileARejectionIsPendingKeepsProOnlyUntilThePaidDate() {
        approve("invoice-1", APPROVED);
        clock.now = EXPIRY.minus(Duration.ofDays(2)); rejectRenewal("invoice-2");
        state.applyLocalCancellation(7L, state.cancellationState(7L));
        assertThat(subscription.getPlan()).isEqualTo(PlanType.PRO);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
        clock.now = clock.now.plusSeconds(1); rejectRenewal("invoice-2");
        state.applyPreapproval("pre-1", preapproval("canceled"));
        assertThat(subscription.getPlan()).isEqualTo(PlanType.PRO);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
    }

    @Test void cancellingDuringTheMarginEndsAccessImmediately() {
        approve("invoice-1", APPROVED);
        clock.now = EXPIRY.plusSeconds(3600); rejectRenewal("invoice-2");
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
        state.applyLocalCancellation(7L, state.cancellationState(7L));
        assertThat(subscription.getPlan()).isEqualTo(PlanType.FREE);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
    }

    @Test void theRegularPriceIsRecordedAndAnnouncedOnlyTheFirstTimeMercadoPagoShowsIt() {
        link.setAmount(new BigDecimal("14900.00")); link.setCurrency("ARS");
        link.setRegularAmount(new BigDecimal("24900.00")); link.setPromoMonths(6);
        when(payments.countPromotionalMonthsPaid(5L)).thenReturn(5L, 6L);
        assertThat(state.duePriceChange("pre-1")).isEmpty();
        assertThat(state.duePriceChange("pre-1")).isPresent();
        state.applyPreapproval("pre-1", preapproval("authorized"));
        assertThat(link.getRegularPriceSince()).isEqualTo(clock.instant());
        Instant first = clock.instant();
        clock.now = clock.now.plusSeconds(60);
        state.applyPreapproval("pre-1", preapproval("authorized"));
        assertThat(link.getRegularPriceSince()).isEqualTo(first);
        verify(emails, org.mockito.Mockito.times(1)).priceChanging(subscription, 11L, new BigDecimal("24900.00"), "ARS");
    }

    @Test void aCancelledSubscriptionIsNeverAskedForTheRegularPrice() {
        link.setAmount(new BigDecimal("14900.00")); link.setCurrency("ARS");
        link.setRegularAmount(new BigDecimal("24900.00")); link.setPromoMonths(6);
        when(payments.countPromotionalMonthsPaid(5L)).thenReturn(6L);
        state.applyLocalCancellation(7L, state.cancellationState(7L));
        assertThat(state.duePriceChange("pre-1")).isEmpty();
        state.applyPreapproval("pre-1", preapproval("canceled"));
        verify(emails, never()).priceChanging(any(), any(), any(), any());
    }

    @Test void aPauseKeepsThePaidDaysAndNothingElse() {
        approve("invoice-1", APPROVED);
        // As the previous rule left it.
        subscription.setEstado(EstadoSuscripcion.VENCIDA);
        state.applyPreapproval("pre-1", preapproval("paused"));
        assertThat(subscription.getPlan()).isEqualTo(PlanType.PRO);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);

        clock.now = EXPIRY;
        state.applyPreapproval("pre-1", preapproval("paused"));
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.VENCIDA);
    }

    @ParameterizedTest
    @CsvSource({"refunded,refunded", "partially_refunded,accredited", "charged_back,in_process"})
    void givingTheMoneyBackEndsAPausedPro(String status, String detail) {
        approve("invoice-1", APPROVED);
        state.applyPreapproval("pre-1", preapproval("paused"));
        clock.now = clock.now.plusSeconds(1);
        observe("invoice-1", status, detail);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.VENCIDA);
        state.applyPreapproval("pre-1", preapproval("paused"));
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.VENCIDA);
    }

    @Test void aRejectedFirstPaymentNeverEndsTheTrial() {
        subscription.setEstado(EstadoSuscripcion.TRIAL);
        rejectRenewal("invoice-1");
        assertThat(subscription.getPlan()).isEqualTo(PlanType.FREE);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.TRIAL);
        state.applyPreapproval("pre-1", preapproval("authorized"));
        state.applyPreapproval("pre-1", preapproval("paused"));
        assertThat(subscription.getPlan()).isEqualTo(PlanType.FREE);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.TRIAL);
    }

    @Test void cancellingAPaymentThatNeverHappenedKeepsTheTrial() {
        subscription.setEstado(EstadoSuscripcion.TRIAL);
        link.setStatus("pending");
        state.applyLocalCancellation(7L, state.cancellationState(7L));
        assertThat(subscription.getPlan()).isEqualTo(PlanType.FREE);
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.TRIAL);
        assertThat(link.getStatus()).isEqualTo("canceled");
    }

    @ParameterizedTest
    @CsvSource({"canceled", "cancelled", "CANCELLED"})
    void aCheckoutMercadoPagoCancelledKeepsTheTrialAndIsStoredOneWay(String providerSpelling) {
        subscription.setEstado(EstadoSuscripcion.TRIAL);
        link.setStatus("pending");
        state.applyPreapproval("pre-1", preapproval(providerSpelling));
        assertThat(subscription.getEstado()).isEqualTo(EstadoSuscripcion.TRIAL);
        assertThat(link.getStatus()).isEqualTo("canceled");
        assertThat(subscription.getMpStatus()).isEqualTo("canceled");
        assertThat(link.getCancellationConfirmedAt()).isNotNull();
    }

    private void rejectRenewal(String id) {
        var billing = clock.instant().atOffset(ZoneOffset.UTC);
        state.applyAuthorizedPayment(id, new MercadoPagoAuthorizedPaymentResponse(id, "pre-1", "ref-1", "ARS",
                new BigDecimal("24900.00"), "recycling", "rejected", 1, billing, billing, billing,
                new MercadoPagoAuthorizedPaymentResponse.Payment("payment-" + id, "rejected", "cc_rejected")));
    }

    private void approve(String id, Instant approval) {
        var invoice = invoice(id, "approved", "accredited");
        var proof = evidence.verify(invoice, actual(invoice.payment().id(), approval), id, "pre-1", "ref-1", PRICE);
        state.applyAuthorizedPayment(id, invoice, state.paymentContext(id, invoice), proof);
    }

    private void observe(String id, String status, String detail) {
        state.applyAuthorizedPayment(id, invoice(id, status, detail));
    }

    private MercadoPagoAuthorizedPaymentResponse invoice(String id, String status, String detail) {
        return invoice(id, status, detail, "payment-" + id);
    }

    private MercadoPagoAuthorizedPaymentResponse invoice(String id, String status, String detail, String paymentId) {
        return new MercadoPagoAuthorizedPaymentResponse(id, "pre-1", "ref-1", "ARS", new BigDecimal("24900.00"),
                "processed", status, 0, BILLING, BILLING, clock.instant().atOffset(ZoneOffset.UTC),
                new MercadoPagoAuthorizedPaymentResponse.Payment(paymentId, status, detail));
    }

    private MercadoPagoPaymentResponse actual(String id, Instant approval) {
        return new MercadoPagoPaymentResponse(id, "approved", "accredited", 1L, "ref-1", "ARS",
                new BigDecimal("24900.00"), BigDecimal.ZERO, clock.instant().atOffset(ZoneOffset.UTC),
                approval.atOffset(ZoneOffset.UTC));
    }

    private MercadoPagoPreapprovalResponse preapproval(String status) {
        return new MercadoPagoPreapprovalResponse("pre-1", status, null, "ref-1", null, 1L, 2L,
                EXPIRY.atOffset(ZoneOffset.UTC), new MercadoPagoPreapprovalResponse.AutoRecurring(new BigDecimal("24900.00"), "ARS"));
    }

    private static final class MutableClock extends Clock {
        private Instant now;
        private MutableClock(Instant now) { this.now = now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
