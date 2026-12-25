package com.leonardorozza.mvgrreparacionesbackend.cuenta.closure;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Objects;

/** Cancels in Mercado Pago the renewals of closed accounts. Without the integration there is nothing to cancel. */
@Component
@ConditionalOnProperty(name = "mercadopago.enabled", havingValue = "true")
public class WorkshopClosureRenewalScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(WorkshopClosureRenewalScheduler.class);
    private static final int BATCH = 5;

    private final WorkshopClosureEffectWorker worker;

    public WorkshopClosureRenewalScheduler(WorkshopClosureEffectWorker worker) {
        this.worker = Objects.requireNonNull(worker);
    }

    @Scheduled(fixedDelay = 300_000, initialDelay = 60_000)
    public void tick() {
        try {
            for (int handled = 0; handled < BATCH && worker.runNextRenewal(); handled++) { }
        } catch (RuntimeException unavailable) {
            LOG.warn("Cancelación de renovaciones por cierre interrumpida; se reintenta en la próxima ronda (causa: {}).",
                    FailureCause.of(unavailable));
        }
    }
}
