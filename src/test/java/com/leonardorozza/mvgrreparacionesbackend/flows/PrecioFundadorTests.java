package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionProviderLinkRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoAuthorizedPaymentResponse;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoPreapprovalResponse;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.MercadoPagoApprovedPaymentEvidenceClient.ApprovedPaymentEvidence;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.MercadoPagoCheckoutStateService;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.MercadoPagoSubscriptionStateService;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The whole life of a contracted price, seen from what the workshop reads on its plan screen. */
public class PrecioFundadorTests extends IntegrationTestBase {
    private static final BigDecimal FOUNDER = new BigDecimal("14900.00");
    private static final BigDecimal REGULAR = new BigDecimal("24900.00");
    private static final List<String> BILLING = List.of("proximoCobro", "ofertaPro", "accesoProHasta",
            "renovacionCancelada", "cortesiaProHasta", "cobroRechazado", "margenHasta", "renovacion");

    @Autowired private MercadoPagoCheckoutStateService checkout;
    @Autowired private MercadoPagoSubscriptionStateService state;
    @Autowired private SubscriptionProviderLinkRepository links;
    @Autowired private MercadoPagoProperties properties;
    @Autowired private JdbcTemplate jdbc;

    private record Contract(long workshop, long link, String id, String reference) { }

    @BeforeEach
    void founderOffer() {
        properties.setCollectorId(1L);
        properties.setApplicationId(2L);
        properties.setAmount(REGULAR);
        properties.setCurrency("ARS");
        properties.getFounder().setAmount(FOUNDER);
        properties.getFounder().setMonths(6);
        placesLeft(5);
    }

    @AfterEach
    void withoutOffer() {
        properties.setFounder(new MercadoPagoProperties.Founder());
        properties.setAmount(REGULAR);
    }

    @Test
    void paysSixMonthsAtTheFounderPriceAndThenTheRegularOne() throws Exception {
        String token = workshop();
        var offer = plan(token).path("ofertaPro");
        assertThat(offer.path("precioMensual").decimalValue()).isEqualByComparingTo(FOUNDER);
        assertThat(offer.path("precioDespues").decimalValue()).isEqualByComparingTo(REGULAR);
        assertThat(offer.path("mesesPromocion").asInt()).isEqualTo(6);
        assertThat(plan(token).path("renovacion").isNull()).isTrue();

        var contract = subscribe(token);
        // A later change of the configured price does not reach whoever already contracted.
        properties.setAmount(new BigDecimal("31000.00"));
        for (int month = 5; month >= 0; month--) {
            assertThat(state.duePriceChange(contract.id())).isEmpty();
            pay(contract, FOUNDER, month);
        }
        var renewal = plan(token).path("renovacion");
        assertThat(renewal.path("estado").asText()).isEqualTo("ACTIVA");
        assertThat(renewal.path("precioMensual").decimalValue()).isEqualByComparingTo(FOUNDER);
        assertThat(renewal.path("precioDespues").decimalValue()).isEqualByComparingTo(REGULAR);
        assertThat(renewal.path("cobrosPromocionRestantes").asInt()).isZero();

        assertThat(state.duePriceChange(contract.id())).hasValueSatisfying(due -> {
            assertThat(due.regularAmount()).isEqualByComparingTo(REGULAR);
            assertThat(due.externalReference()).isEqualTo(contract.reference());
        });
        state.applyPreapproval(contract.id(), remote(contract, "authorized", REGULAR));
        assertThat(state.duePriceChange(contract.id())).isEmpty();
        renewal = plan(token).path("renovacion");
        assertThat(renewal.path("precioMensual").decimalValue()).isEqualByComparingTo(REGULAR);
        assertThat(renewal.path("precioDespues").isNull()).isTrue();
        assertThat(renewal.path("cobrosPromocionRestantes").isNull()).isTrue();

        // Mercado Pago keeps the old amount on a charge it had already generated: it is still a valid payment.
        pay(contract, FOUNDER, 0);
        pay(contract, REGULAR, 0);
        assertThat(plan(token).path("plan").asText()).isEqualTo("PRO");
    }

    @Test
    void anAmountNobodyContractedIsRefused() throws Exception {
        var contract = subscribe(workshop());
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> pay(contract, new BigDecimal("1000.00"), 0))
                .isInstanceOf(com.leonardorozza.mvgrreparacionesbackend.exceptions.PagoException.class);
    }

    @Test
    void whoeverCancelsAndComesBackKeepsTheMonthsLeftEvenWithoutPlaces() throws Exception {
        String token = workshop();
        var contract = subscribe(token);
        pay(contract, FOUNDER, 3);
        pay(contract, FOUNDER, 2);
        cancel(contract);
        properties.getFounder().setQuota(0);

        var offer = plan(token).path("ofertaPro");
        assertThat(offer.path("precioMensual").decimalValue()).isEqualByComparingTo(FOUNDER);
        assertThat(offer.path("mesesPromocion").asInt()).isEqualTo(4);
        var again = subscribe(token);
        assertThat(plan(token).path("renovacion").path("cobrosPromocionRestantes").asInt()).isEqualTo(4);
        for (int payment = 0; payment < 4; payment++) {
            assertThat(state.duePriceChange(again.id())).isEmpty();
            pay(again, FOUNDER, 0);
        }
        assertThat(state.duePriceChange(again.id())).isPresent();
    }

    @Test
    void theLastPlaceIsHeldByAnOpenCheckoutAndReturnedWhenItIsDropped() throws Exception {
        String first = workshop(), second = workshop();
        placesLeft(1);
        var contract = subscribe(first);
        var offer = plan(second).path("ofertaPro");
        assertThat(offer.path("precioMensual").decimalValue()).isEqualByComparingTo(REGULAR);
        assertThat(offer.path("precioDespues").isNull()).isTrue();
        assertThat(offer.path("mesesPromocion").isNull()).isTrue();

        cancel(contract);
        assertThat(plan(second).path("ofertaPro").path("precioMensual").decimalValue()).isEqualByComparingTo(FOUNDER);
    }

    @Test
    void anAbandonedCheckoutStopsHoldingItsPlaceAfterTwoDays() throws Exception {
        String first = workshop(), second = workshop();
        placesLeft(1);
        var prepared = checkout.prepare(tallerIdFromToken(first));
        assertThat(plan(second).path("ofertaPro").path("precioDespues").isNull()).isTrue();
        jdbc.update("UPDATE subscription_provider_links SET created_at = ? WHERE id = ?",
                Timestamp.from(Instant.now().minus(49, ChronoUnit.HOURS)), prepared.linkId());
        assertThat(plan(second).path("ofertaPro").path("precioDespues").isNull()).isFalse();
    }

    @Test
    void anUnpaidCheckoutIsOnlyReusedWhileItsPriceIsTheOfferedOne() throws Exception {
        long workshop = tallerIdFromToken(workshop());
        var first = checkout.prepare(workshop);
        assertThat(first.price().amount()).isEqualByComparingTo(FOUNDER);
        checkout.markAttemptFailed(first.linkId());
        var retried = checkout.prepare(workshop);
        assertThat(retried.idempotencyKey()).isEqualTo(first.idempotencyKey());
        assertThat(retried.price().sameTermsAs(first.price())).isTrue();

        // Its page never opened: it is dropped here, and a new key goes with the new amount.
        checkout.markAttemptFailed(first.linkId());
        properties.getFounder().setQuota(0);
        var replaced = checkout.prepare(workshop);
        assertThat(replaced.linkId()).isNotEqualTo(first.linkId());
        assertThat(replaced.idempotencyKey()).isNotEqualTo(first.idempotencyKey());
        assertThat(replaced.price().amount()).isEqualByComparingTo(REGULAR);
        assertThat(links.findById(first.linkId()).orElseThrow().getStatus()).isEqualTo("canceled");

        // Its page did open: somebody has to cancel it in Mercado Pago first.
        checkout.complete(replaced.linkId(), new MercadoPagoPreapprovalResponse("pre-" + replaced.linkId(), "pending",
                "https://www.mercadopago.com.ar/checkout", replaced.externalReference(), null, 1L, 2L, null, null));
        assertThat(checkout.prepare(workshop).existing()).isTrue();
        placesLeft(5);
        assertThat(checkout.prepare(workshop).outdated()).isTrue();
        assertThat(links.findById(replaced.linkId()).orElseThrow().getStatus()).isEqualTo("pending");
    }

    @Test
    void aPausedSubscriptionIsShownAndKeepsThePaidDays() throws Exception {
        String token = workshop();
        var contract = subscribe(token);
        pay(contract, FOUNDER, 0);
        state.applyPreapproval(contract.id(), remote(contract, "paused", FOUNDER));
        var plan = plan(token);
        assertThat(plan.path("renovacion").path("estado").asText()).isEqualTo("PAUSADA");
        assertThat(plan.path("plan").asText()).isEqualTo("PRO");
        assertThat(plan.path("estado").asText()).isEqualTo("ACTIVA");
        assertThat(plan.path("limiteReparacionesMes").isNull()).isTrue();
        assertThat(state.duePriceChange(contract.id())).isEmpty();

        cancel(contract);
        plan = plan(token);
        assertThat(plan.path("renovacion").isNull()).isTrue();
        assertThat(plan.path("renovacionCancelada").asBoolean()).isTrue();
        assertThat(plan.path("plan").asText()).isEqualTo("PRO");
        assertThat(plan.path("estado").asText()).isEqualTo("ACTIVA");
    }

    @Test
    void comingBackAfterAnExpiredTermAndNotPayingChangesNothing() throws Exception {
        String token = workshop();
        var contract = subscribe(token);
        pay(contract, FOUNDER, 0);
        cancel(contract);
        jdbc.update("UPDATE suscripciones SET pro_paid_through = ? WHERE taller_id = ?",
                Timestamp.from(Instant.now().minus(1, ChronoUnit.HOURS)), contract.workshop());
        assertThat(plan(token).path("plan").asText()).isEqualTo("FREE");

        checkout.markAttemptFailed(checkout.prepare(contract.workshop()).linkId());
        assertThat(plan(token).path("plan").asText()).isEqualTo("FREE");
        assertThat(plan(token).path("estado").asText()).isEqualTo("ACTIVA");
        var again = subscribe(token);
        assertThat(plan(token).path("plan").asText()).isEqualTo("FREE");
        state.applyPreapproval(again.id(), remote(again, "paused", FOUNDER));
        assertThat(plan(token).path("estado").asText()).isEqualTo("ACTIVA");
    }

    /** Security finding: the plan endpoint is open to employees, but what the workshop pays is not theirs to read. */
    @Test
    void anEmployeeReadsTheFeaturesButNeverTheBilling() throws Exception {
        String owner = workshop();
        String email = "empleado-" + UUID.randomUUID() + "@test.com";
        authPost("/api/usuarios", owner, json(Map.of(
                "username", "Empleado", "email", email, "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail(email);
        String employee = login(email, "secret123");
        pay(subscribe(owner), FOUNDER, 0);

        var full = plan(owner);
        for (String field : List.of("proximoCobro", "ofertaPro", "accesoProHasta", "renovacion",
                "renovacionCancelada", "cobroRechazado")) {
            assertThat(full.path(field).isNull()).as("owner reads %s", field).isFalse();
        }

        var limited = plan(employee);
        for (String field : BILLING) {
            assertThat(limited.has(field)).as("%s stays in the contract", field).isTrue();
            assertThat(limited.path(field).isNull()).as("employee does not read %s", field).isTrue();
        }
        for (String field : List.of("plan", "estado", "fechaInicio", "fechaFinTrial", "reparacionesEsteMes",
                "limiteReparacionesMes", "funciones", "diasRestantesPrueba", "soloLectura")) {
            assertThat(limited.path(field)).as("employee still reads %s", field).isEqualTo(full.path(field));
        }
        assertThat(limited.path("funciones").path("inventario").asBoolean()).isTrue();
    }

    private String workshop() throws Exception {
        return registrar("Taller Fundador", "fundador-" + UUID.randomUUID() + "@test.com");
    }

    private JsonNode plan(String token) throws Exception {
        return node(authGet("/api/suscripcion", token));
    }

    /** The database is shared with other tests: places are counted from the ones already taken. */
    private void placesLeft(int places) {
        long taken = links.countOtherFounders(-1L, Instant.now().minus(48, ChronoUnit.HOURS));
        properties.getFounder().setQuota((int) taken + places);
    }

    private Contract subscribe(String token) throws Exception {
        long workshop = tallerIdFromToken(token);
        var prepared = checkout.prepare(workshop);
        var contract = new Contract(workshop, prepared.linkId(), "pre-" + UUID.randomUUID(), prepared.externalReference());
        checkout.complete(contract.link(), remote(contract, "pending", prepared.price().amount()));
        state.applyPreapproval(contract.id(), remote(contract, "authorized", prepared.price().amount()));
        return contract;
    }

    private void cancel(Contract contract) {
        state.applyLocalCancellation(contract.workshop(), state.cancellationState(contract.workshop()));
    }

    private void pay(Contract contract, BigDecimal amount, int monthsAgo) {
        String invoiceId = "invoice-" + UUID.randomUUID();
        OffsetDateTime at = OffsetDateTime.now(ZoneOffset.UTC).minusMonths(monthsAgo).minusSeconds(5);
        var invoice = new MercadoPagoAuthorizedPaymentResponse(invoiceId, contract.id(), contract.reference(), "ARS",
                amount, "processed", "approved", 0, at, at, at,
                new MercadoPagoAuthorizedPaymentResponse.Payment("payment-" + invoiceId, "approved", "accredited"));
        state.applyAuthorizedPayment(invoiceId, invoice, state.paymentContext(invoiceId, invoice),
                new ApprovedPaymentEvidence(invoiceId, contract.id(), contract.reference(), "payment-" + invoiceId,
                        at.toInstant(), amount, "ARS"));
    }

    private static MercadoPagoPreapprovalResponse remote(Contract contract, String status, BigDecimal amount) {
        return new MercadoPagoPreapprovalResponse(contract.id(), status, "https://www.mercadopago.com.ar/checkout",
                contract.reference(), null, 1L, 2L, OffsetDateTime.now(ZoneOffset.UTC).plusMonths(1),
                new MercadoPagoPreapprovalResponse.AutoRecurring(amount, "ARS"));
    }
}
