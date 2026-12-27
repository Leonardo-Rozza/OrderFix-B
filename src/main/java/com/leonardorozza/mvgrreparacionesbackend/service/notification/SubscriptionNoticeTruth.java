package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionPaymentRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionProviderLinkRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.email.SubscriptionEmailType;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.SubscriptionEntitlementPolicy;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.SubscriptionEntitlementService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** Whether what an email says is still true, checked right before it is sent. */
@Component
@RequiredArgsConstructor
public class SubscriptionNoticeTruth {
    private final SubscriptionEntitlementService entitlements;
    private final SubscriptionProviderLinkRepository links;
    private final SubscriptionPaymentRepository payments;
    private final BusinessCalendar calendar;
    private final Clock clock;

    boolean stillTrue(SubscriptionEmailType type, String key, Suscripcion subscription, Instant date) {
        return switch (type) {
            // A receipt stays true.
            case PRO_ACTIVADO, PAGO_RECIBIDO, PRO_RECUPERADO -> true;
            case COBRO_RECHAZADO -> (date == null || clock.instant().isBefore(date))
                    && !renewalStopped(subscription)
                    && payments.findByProviderAndExternalAuthorizedPaymentId("MERCADO_PAGO",
                                    key.substring("invoice:".length()))
                            .map(payment -> "rejected".equals(payment.getPaymentStatus())).orElse(false);
            case PRECIO_POR_CAMBIAR -> date != null && clock.instant().isBefore(date) && !renewalStopped(subscription);
            case RENOVACION_CANCELADA -> date != null && clock.instant().isBefore(date)
                    && entitlements.resolve(subscription).renovacionCancelada();
            case PRO_POR_TERMINAR -> {
                var entitlement = entitlements.resolve(subscription);
                yield date != null && clock.instant().isBefore(date) && entitlement.cortesiaProHasta() == null
                        && entitlement.renovacionCancelada() && entitlement.accesoProHasta() != null
                        && entitlement.accesoProHasta().truncatedTo(ChronoUnit.MICROS).equals(date);
            }
            // Courtesy and paid access both show up as PRO.
            case PRO_TERMINADO -> !entitlements.resolve(subscription).tieneAccesoPro();
            case PRUEBA_POR_TERMINAR -> {
                var entitlement = entitlements.resolve(subscription);
                yield date != null && entitlement.estado() == EstadoSuscripcion.TRIAL
                        && entitlement.cortesiaProHasta() == null && subscription.getFechaFinTrial() != null
                        && subscription.getFechaFinTrial().equals(date.atZone(calendar.zone()).toLocalDate());
            }
        };
    }

    private boolean renewalStopped(Suscripcion subscription) {
        return links.findFirstBySuscripcionIdAndCurrentTrueOrderByIdDesc(subscription.getId())
                .map(SubscriptionEntitlementPolicy::renewalStopped).orElse(true);
    }
}
