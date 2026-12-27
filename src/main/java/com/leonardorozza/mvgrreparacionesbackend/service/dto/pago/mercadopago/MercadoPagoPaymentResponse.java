package com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MercadoPagoPaymentResponse(
        String id,
        String status,
        @JsonProperty("status_detail") String statusDetail,
        @JsonProperty("collector_id") Long collectorId,
        @JsonProperty("external_reference") String externalReference,
        @JsonProperty("currency_id") String currencyId,
        @JsonProperty("transaction_amount") BigDecimal transactionAmount,
        @JsonProperty("transaction_amount_refunded") BigDecimal transactionAmountRefunded,
        @JsonProperty("date_last_updated") OffsetDateTime dateLastUpdated,
        @JsonProperty("date_approved") OffsetDateTime dateApproved,
        @JsonProperty("operation_type") String operationType
) {
    public MercadoPagoPaymentResponse(
            String id,
            String status,
            String statusDetail,
            Long collectorId,
            String externalReference,
            String currencyId,
            BigDecimal transactionAmount,
            BigDecimal transactionAmountRefunded,
            OffsetDateTime dateLastUpdated,
            OffsetDateTime dateApproved) {
        this(id, status, statusDetail, collectorId, externalReference, currencyId,
                transactionAmount, transactionAmountRefunded, dateLastUpdated, dateApproved, null);
    }

    public MercadoPagoPaymentResponse(
            String id,
            String status,
            String statusDetail,
            Long collectorId,
            String externalReference,
            String currencyId,
            BigDecimal transactionAmount,
            BigDecimal transactionAmountRefunded,
            OffsetDateTime dateLastUpdated) {
        this(id, status, statusDetail, collectorId, externalReference, currencyId,
                transactionAmount, transactionAmountRefunded, dateLastUpdated, null);
    }

    /** Mercado Pago checks the card with a $0 payment when the first charge comes later: no money, no invoice. */
    public boolean cardValidation() {
        return "card_validation".equals(operationType)
                && transactionAmount != null && transactionAmount.signum() == 0;
    }
}
