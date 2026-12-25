package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.PagoException;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoPreapprovalResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.util.Map;

/** Reads and changes an existing Mercado Pago subscription. Provider bodies never leave this class. */
@Component
@Slf4j
public class MercadoPagoPreapprovalClient {
    private static final String CANCELLED = "cancelled";

    private final MercadoPagoProperties properties;
    private final RestClient restClient;
    private final MercadoPagoResponseValidator validator;

    public MercadoPagoPreapprovalClient(MercadoPagoProperties properties,
                                        @Qualifier("mercadoPagoRestClient") RestClient restClient,
                                        MercadoPagoResponseValidator validator) {
        this.properties = properties;
        this.restClient = restClient;
        this.validator = validator;
    }

    /** The provider spells it with two l; both spellings are accepted and one is stored. */
    public static boolean isCancelled(String status) {
        return CANCELLED.equalsIgnoreCase(status) || "canceled".equalsIgnoreCase(status);
    }

    /** The subscription exactly as Mercado Pago has it, checked against the expected identity but not its price. */
    public MercadoPagoPreapprovalResponse read(String id, String externalReference) {
        requireSafeId(id);
        MercadoPagoPreapprovalResponse response;
        try {
            response = restClient.get().uri("/preapproval/{id}", id)
                    .header(HttpHeaders.AUTHORIZATION, bearer())
                    .retrieve()
                    .onStatus(status -> !status.is2xxSuccessful(), (request, reply) -> {
                        log.error("Fallo MP al consultar una suscripción (status={}).", reply.getStatusCode().value());
                        throw unavailable();
                    })
                    .body(MercadoPagoPreapprovalResponse.class);
        } catch (RestClientException failure) {
            logFailure("consultar", failure);
            throw unavailable();
        }
        validator.validateIdentity(response, id, externalReference);
        return response;
    }

    /**
     * Cancellation is final and a repeated one is answered with 400, so an answer that was lost or refused is
     * resolved by reading.
     *
     * @return true only when Mercado Pago says it is cancelled
     */
    public boolean cancel(String id, String externalReference) {
        requireSafeId(id);
        try {
            var response = put(id, Map.of("status", CANCELLED));
            validator.validateIdentity(response, id, externalReference);
            if (isCancelled(response.status())) return true;
        } catch (PagoException | RestClientException unconfirmed) {
            log.warn("Mercado Pago no confirmó una cancelación; se consulta su estado (causa: {}).",
                    FailureCause.of(unconfirmed));
        }
        return isCancelled(read(id, externalReference).status());
    }

    /** Applies to charges generated from now on; those already generated keep the previous amount. */
    public MercadoPagoPreapprovalResponse changeAmount(String id, String externalReference, BigDecimal amount) {
        requireSafeId(id);
        try {
            var response = put(id, Map.of("auto_recurring", Map.of("transaction_amount", amount)));
            validator.validateIdentity(response, id, externalReference);
            return response;
        } catch (RestClientException failure) {
            logFailure("cambiar el importe de", failure);
            throw new PagoException("No se pudo cambiar el importe de la suscripción en Mercado Pago.");
        }
    }

    private MercadoPagoPreapprovalResponse put(String id, Map<String, Object> body) {
        return restClient.put().uri("/preapproval/{id}", id)
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .contentType(MediaType.APPLICATION_JSON).body(body)
                .retrieve()
                .onStatus(status -> !status.is2xxSuccessful(), (request, reply) -> {
                    log.warn("Mercado Pago no aceptó el cambio de una suscripción (status={}).", reply.getStatusCode().value());
                    throw new PagoException("Mercado Pago no aceptó el cambio de la suscripción.");
                })
                .body(MercadoPagoPreapprovalResponse.class);
    }

    private void requireSafeId(String id) {
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,255}")
                || properties.getCollectorId() == null || properties.getApplicationId() == null) {
            throw unavailable();
        }
    }

    private String bearer() {
        return "Bearer " + properties.getAccessToken();
    }

    private static PagoException unavailable() {
        return new PagoException("No se pudo consultar la suscripción en Mercado Pago.");
    }

    private void logFailure(String operation, RestClientException failure) {
        log.error("Fallo MP al {} una suscripción ({}).", operation,
                failure instanceof RestClientResponseException reply
                        ? "status=" + reply.getStatusCode().value() : failure.getClass().getSimpleName());
    }
}
