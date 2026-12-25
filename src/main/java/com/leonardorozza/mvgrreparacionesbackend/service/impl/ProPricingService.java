package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureEffects;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.SubscriptionProviderLink;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionPaymentRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionProviderLinkRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.RenovacionProResponseDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.util.Locale;

/** The price a workshop would contract today, and the one it already contracted. */
@Service
@RequiredArgsConstructor
public class ProPricingService {
    /** An opened checkout holds a founder place this long; afterwards somebody else may take it. */
    static final Duration RESERVATION = Duration.ofHours(48);

    private final MercadoPagoProperties properties;
    private final SubscriptionProviderLinkRepository links;
    private final SubscriptionPaymentRepository payments;
    private final WorkshopClosureEffects closureEffects;
    private final Clock clock;

    /** @param promoMonthsLeft months still at the promotional price for this workshop; 0 without a promotion */
    public record Offer(ContractedPrice price, int promoMonthsLeft) { }

    @Transactional(readOnly = true)
    public Offer offer(Suscripcion subscription) {
        var regular = new Offer(ContractedPrice.regular(properties.getAmount(), properties.getCurrency()), 0);
        var founder = properties.getFounder();
        if (!founder.appliesTo(properties.getAmount())) return regular;
        long paid = payments.countPromotionalMonthsPaid(subscription.getId());
        if (paid >= founder.getMonths()) return regular;
        // Whoever already paid with it keeps the months left, even after cancelling and with every place taken.
        if (paid == 0 && (founder.getQuota() <= 0
                || links.countOtherFounders(subscription.getId(), clock.instant().minus(RESERVATION))
                        >= founder.getQuota())) return regular;
        return new Offer(new ContractedPrice(founder.getAmount(), properties.getCurrency(), properties.getAmount(),
                founder.getMonths()), (int) (founder.getMonths() - paid));
    }

    /** Null unless Mercado Pago has a live subscription for this workshop: authorized or paused, not cancelled. */
    @Transactional(readOnly = true)
    public RenovacionProResponseDto renewal(Suscripcion subscription) {
        SubscriptionProviderLink link =
                links.findFirstBySuscripcionIdAndCurrentTrueOrderByIdDesc(subscription.getId()).orElse(null);
        if (!SubscriptionEntitlementPolicy.isCurrentBinding(subscription, link)
                || SubscriptionEntitlementPolicy.renewalStopped(link) || closureEffects.blocksRenewal(link.getId())) {
            return null;
        }
        var status = switch (link.getStatus() == null ? "" : link.getStatus().toLowerCase(Locale.ROOT)) {
            case "authorized" -> RenovacionProResponseDto.Estado.ACTIVA;
            case "paused" -> RenovacionProResponseDto.Estado.PAUSADA;
            default -> null;
        };
        if (status == null) return null;
        var price = ContractedPrice.of(link, properties);
        if (price.amount() == null || price.currency() == null) return null;
        if (!price.promotional() || link.getRegularPriceSince() != null) {
            return new RenovacionProResponseDto(status,
                    price.promotional() ? price.regularAmount() : price.amount(), price.currency(), null, null);
        }
        long left = Math.max(0, price.promoMonths() - payments.countPromotionalMonthsPaid(subscription.getId()));
        return new RenovacionProResponseDto(status, price.amount(), price.currency(), price.regularAmount(), (int) left);
    }
}
