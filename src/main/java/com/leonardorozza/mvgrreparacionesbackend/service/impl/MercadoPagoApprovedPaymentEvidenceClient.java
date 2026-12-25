package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import lombok.extern.slf4j.Slf4j;
import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.PagoException;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoAuthorizedPaymentResponse;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoPaymentResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;

/** Explicit read-only evidence lookup; no startup, scheduler or entitlement side effects. */
@Component
@Slf4j
public final class MercadoPagoApprovedPaymentEvidenceClient {

    private final MercadoPagoProperties properties;
    private final RestClient restClient;
    private final MercadoPagoResponseValidator validator;
    private final Clock clock;

    @Autowired
    public MercadoPagoApprovedPaymentEvidenceClient(
            MercadoPagoProperties properties,
            @Qualifier("mercadoPagoRestClient") RestClient restClient,
            MercadoPagoResponseValidator validator) {
        this(properties, restClient, validator, Clock.systemUTC());
    }

    public MercadoPagoApprovedPaymentEvidenceClient(
            MercadoPagoProperties properties,
            RestClient restClient,
            MercadoPagoResponseValidator validator,
            Clock clock) {
        this.properties = properties;
        this.restClient = restClient;
        this.validator = validator;
        this.clock = clock;
    }

    public ApprovedPaymentEvidence inspect(
            MercadoPagoAuthorizedPaymentResponse invoice,
            String expectedInvoiceId,
            String expectedPreapprovalId,
            String expectedExternalReference,
            ContractedPrice price) {
        String token = properties.getAccessToken();
        if (!properties.isEnabled() || token == null || token.isBlank()) {
            throw unavailable();
        }
        String paymentId = validator.requireApprovedPaymentInvoiceBinding(
                invoice, expectedInvoiceId, expectedPreapprovalId, expectedExternalReference, price);

        MercadoPagoPaymentResponse payment;
        try {
            payment = restClient.get().uri("/v1/payments/{id}", paymentId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .retrieve()
                    .onStatus(status -> !status.is2xxSuccessful(), (request, response) -> {
                        log.error("Fallo MP al comprobar un pago aprobado (status={}).", response.getStatusCode().value());
                        throw unavailable();
                    })
                    .body(MercadoPagoPaymentResponse.class);
        } catch (RestClientException failure) {
            // Provider bodies and parser/transport causes must not escape this evidence boundary.
            log.error("Fallo MP al comprobar un pago aprobado (causa: {}).", FailureCause.of(failure));
            throw unavailable();
        }
        return verify(invoice, payment, expectedInvoiceId, expectedPreapprovalId, expectedExternalReference, price);
    }

    public ApprovedPaymentEvidence verify(
            MercadoPagoAuthorizedPaymentResponse invoice,
            MercadoPagoPaymentResponse payment,
            String expectedInvoiceId,
            String expectedPreapprovalId,
            String expectedExternalReference,
            ContractedPrice price) {
        Instant approvedAt = validator.requireApprovedPaymentEvidence(
                payment, invoice, expectedInvoiceId, expectedPreapprovalId, expectedExternalReference,
                price, clock.instant());
        return new ApprovedPaymentEvidence(expectedInvoiceId, expectedPreapprovalId,
                expectedExternalReference, payment.id(), approvedAt, payment.transactionAmount(),
                payment.currencyId().toUpperCase(Locale.ROOT));
    }

    private static PagoException unavailable() {
        return new PagoException("No se pudo consultar la aprobación del pago de la suscripción.");
    }

    public record ApprovedPaymentEvidence(
            String invoiceId,
            String preapprovalId,
            String externalReference,
            String paymentId,
            Instant approvedAt,
            BigDecimal amount,
            String currency) {
        @Override
        public String toString() {
            return "ApprovedPaymentEvidence[redacted]";
        }
    }
}
