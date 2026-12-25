package com.leonardorozza.mvgrreparacionesbackend;

import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.PagoException;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoAuthorizedPaymentResponse;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoPaymentResponse;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.ContractedPrice;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.MercadoPagoApprovedPaymentEvidenceClient;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.MercadoPagoResponseValidator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class MercadoPagoApprovedPaymentEvidenceClientTests {

    private static final String API_URL = "https://api.mercadopago.test";
    private static final String REFERENCE = "ofx_approval_evidence";
    private static final Instant NOW = Instant.parse("2026-10-10T12:00:00Z");
    private static final Instant APPROVAL = Instant.parse("2026-10-08T13:15:30Z");
    private static final OffsetDateTime SCHEDULED = OffsetDateTime.parse("2026-10-05T13:15:30Z");
    private static final ContractedPrice PRICE = ContractedPrice.regular(new BigDecimal("24900.00"), "ARS");
    private MercadoPagoProperties properties;
    private MercadoPagoResponseValidator validator;
    private RestClient restClient;
    private MockRestServiceServer server;
    private MercadoPagoApprovedPaymentEvidenceClient evidenceClient;

    @BeforeEach
    void setUp() {
        properties = new MercadoPagoProperties();
        properties.setEnabled(true);
        properties.setCheckoutEnabled(false);
        properties.setAccessToken("TEST-approval-token");
        properties.setCollectorId(100200300L);
        properties.setAmount(new BigDecimal("24900.00"));
        properties.setCurrency("ARS");
        validator = new MercadoPagoResponseValidator(properties);
        RestClient.Builder builder = RestClient.builder().baseUrl(API_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        restClient = builder.build();
        evidenceClient = new MercadoPagoApprovedPaymentEvidenceClient(
                properties, restClient, validator, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @AfterEach
    void verifyNoUnexpectedRequests() {
        server.verify();
    }

    @Test
    void paymentDtoPreservesActualApprovalDateInsteadOfAnotherProviderDate() {
        server.expect(requestTo(API_URL + "/v1/payments/7001"))
                .andRespond(withSuccess("""
                        {"id":"7001","status":"approved","date_approved":"2026-10-08T10:15:30-03:00",
                         "date_created":"2026-10-05T10:15:30-03:00",
                         "date_last_updated":"2026-10-09T10:15:30-03:00"}
                        """, MediaType.APPLICATION_JSON));

        MercadoPagoPaymentResponse payment = restClient.get().uri("/v1/payments/7001")
                .retrieve().body(MercadoPagoPaymentResponse.class);

        assertThat(payment).hasFieldOrPropertyWithValue(
                "dateApproved", OffsetDateTime.parse("2026-10-08T13:15:30Z"));
    }

    @Test
    void delayedApprovalProducesActualVerifiedFactsWithoutCalculatingAPaidPeriod() {
        expectPayment(paymentJson("2026-10-08T10:15:30-03:00"));

        var evidence = inspect(invoice());

        assertThat(evidence.approvedAt()).isEqualTo(APPROVAL).isNotEqualTo(SCHEDULED.toInstant());
        assertThat(evidence.invoiceId()).isEqualTo("9001");
        assertThat(evidence.preapprovalId()).isEqualTo("pre-1");
        assertThat(evidence.externalReference()).isEqualTo(REFERENCE);
        assertThat(evidence.paymentId()).isEqualTo("7001");
        assertThat(evidence.amount()).isEqualByComparingTo("24900.00");
        assertThat(evidence.currency()).isEqualTo("ARS");
        assertThat(evidence.getClass().isRecord()).isTrue();
        assertThat(evidence.toString()).isEqualTo("ApprovedPaymentEvidence[redacted]")
                .doesNotContain(REFERENCE, "7001", "9001", "24900", "2026");
    }

    @Test
    void approvalAtObservationBoundaryIsAcceptedAndCurrencyIsNormalized() {
        expectPayment(paymentJson(NOW.toString()).replace("\"ARS\"", "\"ars\""));

        var evidence = inspect(invoice());

        assertThat(evidence.approvedAt()).isEqualTo(NOW);
        assertThat(evidence.currency()).isEqualTo("ARS");
    }

    @Test
    void optionalPaymentReferenceDoesNotReplaceTheVerifiedInvoiceBinding() {
        expectPayment(paymentJson(APPROVAL.toString())
                .replace("\"external_reference\":\"" + REFERENCE + "\"", "\"external_reference\":null"));

        assertThat(inspect(invoice()).externalReference()).isEqualTo(REFERENCE);
    }

    @Test
    void legacyConstructorCannotInventApprovalEvidenceFromLastUpdate() {
        var payment = new MercadoPagoPaymentResponse("7001", "approved", "accredited",
                100200300L, REFERENCE, "ARS", new BigDecimal("24900.00"), BigDecimal.ZERO,
                OffsetDateTime.ofInstant(APPROVAL, ZoneOffset.UTC));

        assertThat(payment.dateLastUpdated().toInstant()).isEqualTo(APPROVAL);
        assertThat(payment.dateApproved()).isNull();
        assertThatThrownBy(() -> validator.requireApprovedPaymentEvidence(
                payment, invoice(), "9001", "pre-1", REFERENCE, PRICE, NOW))
                .isInstanceOf(PagoException.class).hasNoCause();
    }

    @Test
    void alreadyFetchedPaymentUsesTheSameStrictFactsWithoutAnotherRequest() {
        var evidence = evidenceClient.verify(invoice(), fetchedPayment("approved", BigDecimal.ZERO,
                OffsetDateTime.ofInstant(APPROVAL, ZoneOffset.UTC)), "9001", "pre-1", REFERENCE, PRICE);

        assertThat(evidence.approvedAt()).isEqualTo(APPROVAL);
        assertThat(evidence.paymentId()).isEqualTo("7001");
        assertThat(evidence.externalReference()).isEqualTo(REFERENCE);
        assertThat(evidence.toString()).isEqualTo("ApprovedPaymentEvidence[redacted]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"pending", "rejected", "charged_back", "refunded", "partially_refunded"})
    void alreadyFetchedNegativePaymentCannotBecomePositiveEvidence(String status) {
        assertSafeFailure(() -> evidenceClient.verify(invoice(), fetchedPayment(status, BigDecimal.ZERO,
                OffsetDateTime.ofInstant(APPROVAL, ZoneOffset.UTC)), "9001", "pre-1", REFERENCE, PRICE));
    }

    @Test
    void alreadyFetchedPaymentRequiresActualDateAndExplicitZeroRefund() {
        assertSafeFailure(() -> evidenceClient.verify(invoice(), fetchedPayment("approved", BigDecimal.ZERO, null),
                "9001", "pre-1", REFERENCE, PRICE));
        assertSafeFailure(() -> evidenceClient.verify(invoice(), fetchedPayment("approved", null,
                OffsetDateTime.ofInstant(APPROVAL, ZoneOffset.UTC)), "9001", "pre-1", REFERENCE, PRICE));
        assertSafeFailure(() -> evidenceClient.verify(invoice(), fetchedPayment("approved", new BigDecimal("1.00"),
                OffsetDateTime.ofInstant(APPROVAL, ZoneOffset.UTC)), "9001", "pre-1", REFERENCE, PRICE));
    }

    @Test
    void alreadyFetchedPaymentStillRejectsForeignInvoiceAndPaymentIdentity() {
        var payment = fetchedPayment("approved", BigDecimal.ZERO, OffsetDateTime.ofInstant(APPROVAL, ZoneOffset.UTC));
        assertSafeFailure(() -> evidenceClient.verify(invoice(), payment, "other-invoice", "pre-1", REFERENCE, PRICE));
        var wrongPayment = new MercadoPagoPaymentResponse("other-payment", "approved", "accredited", 100200300L,
                REFERENCE, "ARS", new BigDecimal("24900.00"), BigDecimal.ZERO,
                OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC), OffsetDateTime.ofInstant(APPROVAL, ZoneOffset.UTC));
        assertSafeFailure(() -> evidenceClient.verify(invoice(), wrongPayment, "9001", "pre-1", REFERENCE, PRICE));
    }

    private MercadoPagoPaymentResponse fetchedPayment(String status, BigDecimal refund, OffsetDateTime approvedAt) {
        return new MercadoPagoPaymentResponse("7001", status, "accredited", 100200300L, REFERENCE, "ARS",
                new BigDecimal("24900.00"), refund, OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC), approvedAt);
    }

    @Test
    void productionConstructorWiresWithoutAClockBeanOrStartupRequest() {
        properties.setEnabled(false);
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(MercadoPagoProperties.class, () -> properties);
            context.registerBean("mercadoPagoRestClient", RestClient.class, () -> restClient);
            context.registerBean(MercadoPagoResponseValidator.class, () -> validator);
            context.register(MercadoPagoApprovedPaymentEvidenceClient.class);
            context.refresh();

            assertThat(context.getBean(MercadoPagoApprovedPaymentEvidenceClient.class)).isNotNull();
            assertThat(context.getBeansOfType(Clock.class)).isEmpty();
        }
    }

    @Test
    void disabledIntegrationRejectsWithoutRequestingPayment() {
        properties.setEnabled(false);

        assertSafeFailure(() -> inspect(invoice()));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void missingTokenRejectsWithoutRequestingPayment(String token) {
        properties.setAccessToken(token);

        assertSafeFailure(() -> inspect(invoice()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidInvoiceBindings")
    void invalidInvoiceBindingRejectsBeforeFetchingPayment(
            String description, MercadoPagoAuthorizedPaymentResponse invoice) {
        assertSafeFailure(() -> inspect(invoice));
    }

    static Stream<Arguments> invalidInvoiceBindings() {
        return Stream.of(
                Arguments.of("absent invoice", null),
                Arguments.of("different invoice", invoice("other", "pre-1", REFERENCE, "7001", "24900.00", "ARS")),
                Arguments.of("different subscription", invoice("9001", "other", REFERENCE, "7001", "24900.00", "ARS")),
                Arguments.of("different reference", invoice("9001", "pre-1", "other", "7001", "24900.00", "ARS")),
                Arguments.of("missing reference", invoice("9001", "pre-1", null, "7001", "24900.00", "ARS")),
                Arguments.of("different amount", invoice("9001", "pre-1", REFERENCE, "7001", "1.00", "ARS")),
                Arguments.of("missing amount", invoice("9001", "pre-1", REFERENCE, "7001", null, "ARS")),
                Arguments.of("different currency", invoice("9001", "pre-1", REFERENCE, "7001", "24900.00", "USD")),
                Arguments.of("missing currency", invoice("9001", "pre-1", REFERENCE, "7001", "24900.00", null)),
                Arguments.of("missing nested payment", invoice("9001", "pre-1", REFERENCE, null, "24900.00", "ARS")));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void absentTrustedIdentifiersRejectBeforeFetchingPayment(String identifier) {
        assertSafeFailure(() -> evidenceClient.inspect(invoice(), identifier, "pre-1", REFERENCE, PRICE));
        assertSafeFailure(() -> evidenceClient.inspect(invoice(), "9001", identifier, REFERENCE, PRICE));
        assertSafeFailure(() -> evidenceClient.inspect(invoice(), "9001", "pre-1", identifier, PRICE));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "../other", "7001?token=private", "7001#fragment", "https://other.test/pay", "%2Fother", "a.b", "7001/extra"})
    void unsafePaymentPathRejectsWithoutAnyRequest(String paymentId) {
        assertSafeFailure(() -> inspect(invoice("9001", "pre-1", REFERENCE, paymentId, "24900.00", "ARS")));
    }

    @Test
    void oversizedPaymentIdentifierRejectsWithoutAnyRequest() {
        assertSafeFailure(() -> inspect(invoice("9001", "pre-1", REFERENCE, "a".repeat(256), "24900.00", "ARS")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidPaymentFields")
    void incompleteOrContradictoryActualPaymentNeverProducesEvidence(
            String description, String original, String replacement) {
        expectPayment(paymentJson(APPROVAL.toString()).replace(original, replacement));

        assertSafeFailure(() -> inspect(invoice()));
    }

    static Stream<Arguments> invalidPaymentFields() {
        return Stream.of(
                Arguments.of("different payment", "\"id\":\"7001\"", "\"id\":\"other\""),
                Arguments.of("missing payment", "\"id\":\"7001\"", "\"id\":null"),
                Arguments.of("foreign collector", "\"collector_id\":100200300", "\"collector_id\":999"),
                Arguments.of("missing collector", "\"collector_id\":100200300", "\"collector_id\":null"),
                Arguments.of("different reference", "\"external_reference\":\"" + REFERENCE + "\"", "\"external_reference\":\"other\""),
                Arguments.of("wrong amount", "\"transaction_amount\":24900.00", "\"transaction_amount\":1"),
                Arguments.of("missing amount", "\"transaction_amount\":24900.00", "\"transaction_amount\":null"),
                Arguments.of("wrong currency", "\"currency_id\":\"ARS\"", "\"currency_id\":\"USD\""),
                Arguments.of("missing currency", "\"currency_id\":\"ARS\"", "\"currency_id\":null"),
                Arguments.of("missing refund", "\"transaction_amount_refunded\":0", "\"transaction_amount_refunded\":null"),
                Arguments.of("partial refund", "\"transaction_amount_refunded\":0", "\"transaction_amount_refunded\":1"),
                Arguments.of("full refund", "\"transaction_amount_refunded\":0", "\"transaction_amount_refunded\":24900"),
                Arguments.of("negative refund", "\"transaction_amount_refunded\":0", "\"transaction_amount_refunded\":-1"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"pending", "authorized", "processed", "rejected", "refunded", "partially_refunded", "charged_back", "cancelled", "APPROVED", " approved "})
    void onlyExactActualApprovedStatusCanProduceEvidence(String status) {
        String replacement = status == null ? "\"status\":null" : "\"status\":\"" + status + "\"";
        expectPayment(paymentJson(APPROVAL.toString()).replace("\"status\":\"approved\"", replacement)
                .replace("\"status_detail\":\"accredited\"", "\"status_detail\":\"reimbursed\""));

        assertSafeFailure(() -> inspect(invoice()));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"2026-10-11T00:00:00Z", "2026-10-10T12:00:00.000000001Z", "2026-10-08T10:15:30", "2026-10-08", "invalid-provider-date", ""})
    void absentFutureOrMalformedApprovalNeverFallsBackToOtherDates(String approval) {
        expectPayment(paymentJson(approval));

        assertSafeFailure(() -> inspect(invoice()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "null", "{malformed-provider-body"})
    void emptyOrMalformedResponseFailsWithoutLeakingParserCauses(String body) {
        expectPayment(body);

        assertSafeFailure(() -> inspect(invoice()));
    }

    @ParameterizedTest
    @ValueSource(ints = {301, 302, 307, 400, 401, 404, 500, 503})
    void nonSuccessfulResponsesIncludingRedirectsAreDeniedWithoutLeakingProviderBody(int status) {
        server.expect(requestTo(API_URL + "/v1/payments/7001"))
                .andRespond(withRawStatus(status).contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.LOCATION, "https://other.test/private")
                        .body("private-provider-body TEST-approval-token"));

        assertSafeFailure(() -> inspect(invoice()));
    }

    @Test
    void transportFailureHasNoRetryOrExposedCause() {
        server.expect(requestTo(API_URL + "/v1/payments/7001"))
                .andRespond(withException(new IOException("private-provider-body TEST-approval-token")));

        assertSafeFailure(() -> inspect(invoice()));
    }

    private void expectPayment(String body) {
        server.expect(requestTo(API_URL + "/v1/payments/7001"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer TEST-approval-token"))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private MercadoPagoApprovedPaymentEvidenceClient.ApprovedPaymentEvidence inspect(
            MercadoPagoAuthorizedPaymentResponse invoice) {
        return evidenceClient.inspect(invoice, "9001", "pre-1", REFERENCE, PRICE);
    }

    private void assertSafeFailure(org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOf(PagoException.class).hasNoCause()
                .hasMessageMatching("No se pudo (consultar|verificar) la aprobación del pago de la suscripción\\.")
                .hasMessageNotContaining("private-provider-body")
                .hasMessageNotContaining("TEST-approval-token")
                .hasMessageNotContaining(REFERENCE);
    }

    private static MercadoPagoAuthorizedPaymentResponse invoice() {
        return invoice("9001", "pre-1", REFERENCE, "7001", "24900.00", "ARS");
    }

    private static MercadoPagoAuthorizedPaymentResponse invoice(
            String id, String preapprovalId, String reference, String paymentId, String amount, String currency) {
        return new MercadoPagoAuthorizedPaymentResponse(id, preapprovalId, reference, currency,
                amount == null ? null : new BigDecimal(amount), "processed", "approved", 0,
                SCHEDULED, SCHEDULED, SCHEDULED.plusHours(1), paymentId == null ? null
                : new MercadoPagoAuthorizedPaymentResponse.Payment(paymentId, "approved", "accredited"));
    }

    private static String paymentJson(String approval) {
        String approvalField = approval == null ? "" : "\"date_approved\":\"" + approval + "\",";
        return """
                {"id":"7001","status":"approved","status_detail":"accredited","collector_id":100200300,
                 "external_reference":"%s","currency_id":"ARS","transaction_amount":24900.00,
                 "transaction_amount_refunded":0,%s"date_created":"2026-10-05T13:15:30Z",
                 "date_last_updated":"2026-10-09T13:15:30Z"}
                """.formatted(REFERENCE, approvalField);
    }
}
