package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureEffects;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionPaymentRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionProviderLinkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/** Resolves one current-link snapshot without modifying expired durable payment evidence. */
@Service
@RequiredArgsConstructor
public class SubscriptionEntitlementService {
    private final SubscriptionProviderLinkRepository links;
    private final SubscriptionPaymentRepository payments;
    private final SubscriptionEntitlementPolicy policy;
    private final WorkshopClosureEffects closureEffects;
    private final Clock clock;
    private final BusinessCalendar calendar;

    @Transactional(readOnly = true)
    public SubscriptionEntitlementPolicy.Entitlement resolve(Suscripcion subscription) {
        var link = links.findFirstBySuscripcionIdAndCurrentTrueOrderByIdDesc(subscription.getId()).orElse(null);
        boolean blocked = link != null && closureEffects.blocksRenewal(link.getId());
        boolean refunded = blocked && subscription.getMpLastAuthorizedPaymentId() != null
                && payments.findByProviderAndExternalAuthorizedPaymentId(
                                "MERCADO_PAGO", subscription.getMpLastAuthorizedPaymentId())
                        .filter(SubscriptionEntitlementPolicy::wasGivenBack).isPresent();
        return policy.resolve(subscription, link, blocked, refunded, clock.instant(), calendar.hoy());
    }
}
