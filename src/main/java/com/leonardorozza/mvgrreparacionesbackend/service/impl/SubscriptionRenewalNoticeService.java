package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionPaymentRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionProviderLinkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/** Reads the latest charge only for the plan screen; feature gates do not need it. */
@Service
@RequiredArgsConstructor
public class SubscriptionRenewalNoticeService {
    private final SubscriptionProviderLinkRepository links;
    private final SubscriptionPaymentRepository payments;
    private final SubscriptionEntitlementPolicy policy;
    private final Clock clock;

    @Transactional(readOnly = true)
    public SubscriptionEntitlementPolicy.RenewalNotice resolve(Suscripcion subscription,
                                                               SubscriptionEntitlementPolicy.Entitlement entitlement) {
        var link = links.findFirstBySuscripcionIdAndCurrentTrueOrderByIdDesc(subscription.getId()).orElse(null);
        var latestId = subscription.getMpLastAuthorizedPaymentId();
        var latest = latestId == null ? null
                : payments.findByProviderAndExternalAuthorizedPaymentId("MERCADO_PAGO", latestId).orElse(null);
        return policy.renewalNotice(subscription, link, latest, entitlement, clock.instant());
    }
}
