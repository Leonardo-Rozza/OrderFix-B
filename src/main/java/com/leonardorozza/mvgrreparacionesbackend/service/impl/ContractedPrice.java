package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.SubscriptionProviderLink;

import java.math.BigDecimal;

/**
 * What one subscription is charged, fixed when its checkout is prepared.
 *
 * @param regularAmount what it is charged after {@code promoMonths} paid months; null without a promotion
 */
public record ContractedPrice(BigDecimal amount, String currency, BigDecimal regularAmount, Integer promoMonths) {

    public static ContractedPrice regular(BigDecimal amount, String currency) {
        return new ContractedPrice(amount, currency, null, null);
    }

    /** Only links written by the version before V70 have no price of their own; there was a single one then. */
    public static ContractedPrice of(SubscriptionProviderLink link, MercadoPagoProperties configured) {
        return link.getAmount() == null
                ? regular(configured.getAmount(), configured.getCurrency())
                : new ContractedPrice(link.getAmount(), link.getCurrency(), link.getRegularAmount(),
                        link.getPromoMonths());
    }

    public boolean promotional() {
        return regularAmount != null;
    }

    /** Both amounts are valid during the change: Mercado Pago keeps the old one on charges already generated. */
    public boolean charges(BigDecimal value, String valueCurrency) {
        return value != null && currency != null && currency.equalsIgnoreCase(valueCurrency)
                && (same(amount, value) || same(regularAmount, value));
    }

    public boolean sameTermsAs(ContractedPrice other) {
        return currency != null && currency.equalsIgnoreCase(other.currency) && same(amount, other.amount)
                && (promotional() ? same(regularAmount, other.regularAmount) : !other.promotional());
    }

    private static boolean same(BigDecimal expected, BigDecimal value) {
        return expected != null && value != null && expected.signum() > 0 && expected.compareTo(value) == 0;
    }
}
