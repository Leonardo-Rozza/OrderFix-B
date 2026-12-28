package com.leonardorozza.mvgrreparacionesbackend.solicitudes;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import com.leonardorozza.mvgrreparacionesbackend.shared.OnDemandWorker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Duration;
import java.util.Optional;

/**
 * Sends on demand on its own thread: after a request commits, when an attempt is due and once after startup. With mail off or a
 * recovery quarantine it does not start, and the emails wait in the table.
 */
@Component
public class ConsumerRequestDispatcher implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(ConsumerRequestDispatcher.class);
    private static final Duration STARTUP_DELAY = Duration.ofSeconds(50);
    private static final Duration PLANNING_RETRY = Duration.ofSeconds(60);
    /** An email that is due but could not be claimed must not turn into a busy loop. */
    private static final Duration MINIMUM_REPLAN = Duration.ofSeconds(30);
    private static final int BATCH = 50;

    private final ConsumerRequestMailer mailer;
    private final OnDemandWorker worker;

    public ConsumerRequestDispatcher(ConsumerRequestMailer mailer, @Value("${mail.enabled:false}") boolean mailEnabled,
            @Value("${ordenfix.recovery.quarantine:false}") String quarantine) {
        this.mailer = mailer;
        this.worker = mailEnabled && "false".equals(quarantine) ? new OnDemandWorker("ordenfix-consumer-request-email",
                STARTUP_DELAY, PLANNING_RETRY, this::pass, this::nextPassIn) : null;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void registered(ConsumerRequestService.Registered event) {
        if (worker != null) worker.planWithin(Duration.ZERO);
    }

    private void pass() {
        try {
            for (int tried = 0; tried < BATCH && mailer.sendNext(); tried++) {
                // One email at a time.
            }
        } catch (RuntimeException failure) {
            LOG.warn("Consumer request email pass interrupted; it is tried again. Cause: {}", FailureCause.of(failure));
        }
    }

    private Optional<Duration> nextPassIn() {
        return mailer.nextDue().map(due -> due.compareTo(MINIMUM_REPLAN) < 0 ? MINIMUM_REPLAN : due);
    }

    @Override public void close() {
        if (worker != null) worker.close();
    }
}
