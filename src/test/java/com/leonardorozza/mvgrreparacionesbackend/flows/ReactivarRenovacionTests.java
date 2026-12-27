package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoAuthorizedPaymentResponse;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoPreapprovalResponse;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.MercadoPagoApprovedPaymentEvidenceClient.ApprovedPaymentEvidence;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.MercadoPagoCheckoutStateService;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.MercadoPagoSubscriptionStateService;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A cancelled renewal can be started again without paying twice for, or losing, the days already paid. */
public class ReactivarRenovacionTests extends IntegrationTestBase {
    private static final BigDecimal FOUNDER = new BigDecimal("14900.00");
    private static final ZoneId BUSINESS = ZoneId.of("America/Argentina/Buenos_Aires");

    @Autowired private MercadoPagoCheckoutStateService checkout;
    @Autowired private MercadoPagoSubscriptionStateService state;
    @Autowired private MercadoPagoProperties properties;
    @Autowired private JdbcTemplate jdbc;

    private record Contract(long workshop, long link, String id, String reference) { }

    private String token;
    private long workshop;
    private Contract first;
    private String firstInvoice;
    private Instant paidThrough;

    @BeforeEach
    void aWorkshopThatPaidAMonthAndCancelled() throws Exception {
        properties.setCollectorId(1L);
        properties.setApplicationId(2L);
        properties.setAmount(new BigDecimal("24900.00"));
        properties.setCurrency("ARS");
        properties.getFounder().setAmount(FOUNDER);
        properties.getFounder().setMonths(6);
        properties.getFounder().setQuota(1_000_000);
        token = registrar("Taller Vuelve", "vuelve-" + UUID.randomUUID() + "@test.com");
        workshop = tallerIdFromToken(token);
        first = open();
        observe(first, "authorized");
        firstInvoice = pay(first, OffsetDateTime.now(ZoneOffset.UTC).minusDays(3), "approved");
        cancel();
        paidThrough = accessUntil();
    }

    @AfterEach
    void withoutOffer() {
        properties.setFounder(new MercadoPagoProperties.Founder());
    }

    @Test
    void reactivatingKeepsThePaidDaysAndChargesWhenTheyEnd() throws Exception {
        var prepared = checkout.prepare(workshop);
        assertThat(prepared.firstCharge().atZone(BUSINESS).toLocalDate())
                .isEqualTo(paidThrough.atZone(BUSINESS).toLocalDate());
        assertStillCancelledWithPro();

        var again = complete(prepared);
        observe(again, "pending");
        assertStillCancelledWithPro();

        observe(again, "authorized");
        var plan = plan();
        assertThat(plan.path("plan").asText()).isEqualTo("PRO");
        assertThat(plan.path("estado").asText()).isEqualTo("ACTIVA");
        assertThat(plan.path("renovacionCancelada").asBoolean()).isFalse();
        assertThat(plan.path("cobroRechazado").asBoolean()).isFalse();
        assertThat(plan.path("margenHasta").isNull()).isTrue();
        assertThat(plan.path("renovacion").path("estado").asText()).isEqualTo("ACTIVA");
        assertThat(plan.path("renovacion").path("cobrosPromocionRestantes").asInt()).isEqualTo(5);
        assertThat(accessUntil()).isEqualTo(paidThrough);
    }

    @Test
    void theFirstChargeAddsAMonthToThePaidDaysOnlyOnce() throws Exception {
        var again = complete(checkout.prepare(workshop));
        observe(again, "authorized");
        var chargedAt = OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(5);
        String invoice = pay(again, chargedAt, "approved");
        Instant expected = paidThrough.atZone(ZoneOffset.UTC).plusMonths(1).toInstant();
        assertThat(accessUntil()).isEqualTo(expected);

        pay(again, invoice, chargedAt, "approved");
        assertThat(accessUntil()).isEqualTo(expected);
        assertThat(plan().path("renovacion").path("cobrosPromocionRestantes").asInt()).isEqualTo(4);
    }

    @Test
    void droppingTheCheckoutLosesNothingAndItCanBeTriedAgain() throws Exception {
        checkout.markAttemptFailed(checkout.prepare(workshop).linkId());
        assertStillCancelledWithPro();

        var dropped = complete(checkout.prepare(workshop));
        observe(dropped, "cancelled");
        assertStillCancelledWithPro();

        var again = complete(checkout.prepare(workshop));
        assertThat(again.link()).isNotEqualTo(dropped.link());
        observe(again, "authorized");
        assertThat(plan().path("renovacionCancelada").asBoolean()).isFalse();
        cancel();
        assertStillCancelledWithPro();
    }

    @ParameterizedTest
    @ValueSource(strings = {"paused", "algo-nuevo"})
    void whatHappensToTheNewSubscriptionDoesNotTouchThePaidDays(String status) throws Exception {
        var again = complete(checkout.prepare(workshop));
        observe(again, "authorized");
        observe(again, status);
        assertThat(plan().path("plan").asText()).isEqualTo("PRO");
        assertThat(plan().path("estado").asText()).isEqualTo("ACTIVA");
        paidDaysEnded(Duration.ofHours(1));
        assertThat(plan().path("plan").asText()).isEqualTo("FREE");
    }

    @Test
    void onlyAReactivatedRenewalGetsTheMargin() throws Exception {
        var again = complete(checkout.prepare(workshop));
        paidDaysEnded(Duration.ofHours(1));
        assertThat(plan().path("plan").asText()).isEqualTo("FREE");
        observe(again, "authorized");
        assertThat(plan().path("plan").asText()).isEqualTo("PRO");
        assertThat(plan().path("margenHasta").isNull()).isFalse();
        paidDaysEnded(Duration.ofDays(3).plusHours(1));
        assertThat(plan().path("plan").asText()).isEqualTo("FREE");
    }

    @Test
    void onTheLastPaidDayTheChargeIsNotDelayed() {
        jdbc.update("UPDATE suscripciones SET pro_paid_through = ? WHERE taller_id = ?",
                Timestamp.from(Instant.now().plusSeconds(1)), workshop);
        assertThat(checkout.prepare(workshop).firstCharge()).isNull();
    }

    @Test
    void aFirstContractIsChargedAtOnceAndARunningOneIsNotDuplicated() throws Exception {
        long other = tallerIdFromToken(registrar("Taller Nuevo", "nuevo-" + UUID.randomUUID() + "@test.com"));
        assertThat(checkout.prepare(other).firstCharge()).isNull();

        observe(complete(checkout.prepare(workshop)), "authorized");
        assertThatThrownBy(() -> checkout.prepare(workshop)).isInstanceOf(ConflictException.class);
    }

    /** Its free days were counted when it was opened: an old one would charge on another date. */
    @Test
    void anOldReactivationCheckoutIsNotReused() {
        var opened = complete(checkout.prepare(workshop));
        assertThat(checkout.prepare(workshop).existing()).isTrue();
        jdbc.update("UPDATE subscription_provider_links SET created_at = ? WHERE id = ?",
                Timestamp.from(Instant.now().minus(61, ChronoUnit.MINUTES)), opened.link());
        assertThat(checkout.prepare(workshop).outdated()).isTrue();
    }

    @Test
    void refundingThePaidMonthEndsItEvenAfterReactivating() throws Exception {
        var again = complete(checkout.prepare(workshop));
        observe(again, "authorized");
        pay(first, firstInvoice, OffsetDateTime.now(ZoneOffset.UTC).minusDays(3), "refunded");
        assertThat(plan().path("plan").asText()).isEqualTo("FREE");
        observe(again, "authorized");
        assertThat(plan().path("plan").asText()).isEqualTo("FREE");
        assertThat(plan().path("renovacion").path("estado").asText()).isEqualTo("ACTIVA");

        pay(again, OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(5), "approved");
        assertThat(plan().path("plan").asText()).isEqualTo("PRO");
    }

    /** Otherwise the workshop would be charged again for something it gave up. */
    @Test
    void refundingTheLastMonthAlsoStopsTheRenewal() throws Exception {
        var again = complete(checkout.prepare(workshop));
        observe(again, "authorized");
        assertThat(state.renewalToStopAfterRefund(workshop)).isEmpty();

        pay(first, firstInvoice, OffsetDateTime.now(ZoneOffset.UTC).minusDays(3), "refunded");
        var toStop = state.renewalToStopAfterRefund(workshop).orElseThrow();
        assertThat(toStop.preapprovalId()).isEqualTo(again.id());

        state.applyLocalCancellation(workshop, toStop);
        assertThat(state.renewalToStopAfterRefund(workshop)).isEmpty();
        assertThat(plan().path("plan").asText()).isEqualTo("FREE");
        assertThat(plan().path("estado").asText()).isEqualTo("ACTIVA");
        assertThat(plan().path("renovacion").isNull()).isTrue();

        var newContract = checkout.prepare(workshop);
        assertThat(newContract.firstCharge()).isNull();
        observe(complete(newContract), "authorized");
        assertThat(state.renewalToStopAfterRefund(workshop)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"partially_refunded", "charged_back"})
    void onlyAFullRefundStopsTheRenewal(String status) throws Exception {
        observe(complete(checkout.prepare(workshop)), "authorized");
        pay(first, firstInvoice, OffsetDateTime.now(ZoneOffset.UTC).minusDays(3), status);
        assertThat(plan().path("plan").asText()).isEqualTo("FREE");
        assertThat(state.renewalToStopAfterRefund(workshop)).isEmpty();
    }

    @Test
    void refundingADuplicatedChargeKeepsProAndTheRenewal() throws Exception {
        var again = complete(checkout.prepare(workshop));
        observe(again, "authorized");
        paidDaysEnded(Duration.ofHours(1));
        jdbc.update("UPDATE subscription_payments SET approved_at = ? WHERE external_authorized_payment_id = ?",
                Timestamp.from(Instant.now().minus(31, ChronoUnit.DAYS)), firstInvoice);
        // Mercado Pago sends milliseconds; the database would round anything finer.
        var at = OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(60).truncatedTo(ChronoUnit.MILLIS);
        String charge = pay(again, at, "approved");
        String duplicate = pay(again, at.plusSeconds(30), "approved");

        for (int observed = 0; observed < 2; observed++) {
            pay(again, duplicate, at.plusSeconds(30), "refunded");
            assertThat(plan().path("estado").asText()).isEqualTo("ACTIVA");
            observe(again, "authorized");
            assertThat(plan().path("plan").asText()).isEqualTo("PRO");
            assertThat(plan().path("estado").asText()).isEqualTo("ACTIVA");
            assertThat(state.renewalToStopAfterRefund(workshop)).isEmpty();
        }

        pay(again, charge, at, "refunded");
        assertThat(plan().path("estado").asText()).isEqualTo("VENCIDA");
        assertThat(state.renewalToStopAfterRefund(workshop)).isPresent();
    }

    @Test
    void refundingADuplicateOfThePreviousSubscriptionKeepsThePaidDays() throws Exception {
        var at = OffsetDateTime.now(ZoneOffset.UTC).minusDays(3).plusMinutes(1);
        String duplicate = pay(first, at, "approved");
        var again = complete(checkout.prepare(workshop));
        observe(again, "authorized");
        pay(first, duplicate, at, "refunded");
        observe(again, "authorized");
        assertThat(plan().path("plan").asText()).isEqualTo("PRO");
        assertThat(state.renewalToStopAfterRefund(workshop)).isEmpty();
    }

    @Test
    void theMonthBeforeIsNotADuplicateOfTheRefundedOne() throws Exception {
        pay(first, OffsetDateTime.now(ZoneOffset.UTC).minusDays(20), "approved");
        observe(complete(checkout.prepare(workshop)), "authorized");
        pay(first, firstInvoice, OffsetDateTime.now(ZoneOffset.UTC).minusDays(3), "refunded");
        assertThat(plan().path("plan").asText()).isEqualTo("FREE");
        assertThat(state.renewalToStopAfterRefund(workshop)).isPresent();
    }

    private void assertStillCancelledWithPro() throws Exception {
        var plan = plan();
        assertThat(plan.path("plan").asText()).isEqualTo("PRO");
        assertThat(plan.path("estado").asText()).isEqualTo("ACTIVA");
        assertThat(plan.path("renovacionCancelada").asBoolean()).isTrue();
        assertThat(plan.path("renovacion").isNull()).isTrue();
        assertThat(plan.path("margenHasta").isNull()).isTrue();
        assertThat(accessUntil()).isEqualTo(paidThrough);
    }

    private JsonNode plan() throws Exception {
        return node(authGet("/api/suscripcion", token));
    }

    private Instant accessUntil() throws Exception {
        return Instant.parse(plan().path("accesoProHasta").asText());
    }

    private void paidDaysEnded(Duration ago) {
        jdbc.update("UPDATE suscripciones SET pro_paid_through = ? WHERE taller_id = ?",
                Timestamp.from(Instant.now().minus(ago)), workshop);
    }

    private Contract open() {
        return complete(checkout.prepare(workshop));
    }

    private Contract complete(MercadoPagoCheckoutStateService.CheckoutPreparation prepared) {
        var contract = new Contract(workshop, prepared.linkId(), "pre-" + UUID.randomUUID(), prepared.externalReference());
        checkout.complete(contract.link(), remote(contract, "pending"));
        return contract;
    }

    private void observe(Contract contract, String status) {
        state.applyPreapproval(contract.id(), remote(contract, status));
    }

    private void cancel() {
        state.applyLocalCancellation(workshop, state.cancellationState(workshop));
    }

    private String pay(Contract contract, OffsetDateTime at, String status) {
        return pay(contract, "invoice-" + UUID.randomUUID(), at, status);
    }

    private String pay(Contract contract, String invoiceId, OffsetDateTime at, String status) {
        var invoice = new MercadoPagoAuthorizedPaymentResponse(invoiceId, contract.id(), contract.reference(), "ARS",
                FOUNDER, "processed", status, 0, at, at, OffsetDateTime.now(ZoneOffset.UTC),
                new MercadoPagoAuthorizedPaymentResponse.Payment("payment-" + invoiceId, status, "accredited"));
        state.applyAuthorizedPayment(invoiceId, invoice, state.paymentContext(invoiceId, invoice),
                !"approved".equals(status) ? null : new ApprovedPaymentEvidence(invoiceId, contract.id(),
                        contract.reference(), "payment-" + invoiceId, at.toInstant(), FOUNDER, "ARS"));
        return invoiceId;
    }

    private static MercadoPagoPreapprovalResponse remote(Contract contract, String status) {
        return new MercadoPagoPreapprovalResponse(contract.id(), status, "https://www.mercadopago.com.ar/checkout",
                contract.reference(), null, 1L, 2L, OffsetDateTime.now(ZoneOffset.UTC).plusMonths(1),
                new MercadoPagoPreapprovalResponse.AutoRecurring(FOUNDER, "ARS"));
    }
}
