package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.ClosureRenewalPort;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.PagoException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Locale;

/** Closing the account must stop the charges. The client checks that the subscription belongs to our account. */
@Component
@ConditionalOnProperty(name = "mercadopago.enabled", havingValue = "true")
public class MercadoPagoClosureRenewalAdapter implements ClosureRenewalPort {
    private final MercadoPagoPreapprovalClient client;

    public MercadoPagoClosureRenewalAdapter(MercadoPagoPreapprovalClient client) {
        this.client = client;
    }

    @Override
    public Observation inspect(Target target) {
        try {
            String status = client.read(target.externalId(), target.externalReference()).status();
            if (MercadoPagoPreapprovalClient.isCancelled(status)) return observed(target, State.CANCELED);
            return observed(target, switch (status.toLowerCase(Locale.ROOT)) {
                case "authorized", "paused", "pending" -> State.ACTIVE;
                default -> State.UNCERTAIN;
            });
        } catch (PagoException unavailable) {
            // The worker gives up after its attempts and leaves it as uncertain, for a person to review.
            return observed(target, State.RETRYABLE);
        }
    }

    @Override
    public Observation cancel(Target target) {
        try {
            return observed(target, client.cancel(target.externalId(), target.externalReference())
                    ? State.CANCELED : State.RETRYABLE);
        } catch (PagoException unavailable) {
            return observed(target, State.RETRYABLE);
        }
    }

    private static Observation observed(Target target, State state) {
        return new Observation(target.externalReference(), target.externalId(), state);
    }
}
