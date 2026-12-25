package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import com.leonardorozza.mvgrreparacionesbackend.shared.OnDemandWorker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Duration;
import java.util.Optional;

/**
 * Sends on demand on its own thread: after a capture commits, when a retry is due and once after startup.
 * With nothing pending it plans nothing, so the sleeping host sees no database traffic.
 */
@Component
public class SubscriptionEmailDispatcher implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(SubscriptionEmailDispatcher.class);
    private static final Duration STARTUP_DELAY = Duration.ofSeconds(45);
    private static final Duration PLANNING_RETRY = Duration.ofSeconds(60);
    /** A due row that could not be claimed must not turn into a busy loop. */
    private static final Duration MINIMUM_REPLAN = Duration.ofSeconds(30);
    private static final int BATCH = 50;

    private final SubscriptionEmailWorker worker;
    private final SubscriptionEmailStore store;
    private final SubscriptionNoticeScan scan;
    private final OnDemandWorker scheduler;
    private volatile boolean scanned;

    public SubscriptionEmailDispatcher(SubscriptionEmailWorker worker, SubscriptionEmailStore store,
                                       SubscriptionEmailSettings settings, SubscriptionNoticeScan scan) {
        this.scan = scan;
        this.worker = worker;
        this.store = store;
        this.scheduler = settings.active() ? new OnDemandWorker("ordenfix-subscription-email", STARTUP_DELAY,
                PLANNING_RETRY, this::pass, this::nextPassIn) : null;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void queued(SubscriptionEmailCapture.Queued event) {
        if (scheduler != null) scheduler.planWithin(Duration.ZERO);
    }

    boolean hasPlannedPass() {
        return scheduler != null && scheduler.hasPlannedPass();
    }

    /** The first pass after startup also runs the dated scan: the host may have slept through 10:00. */
    void pass() {
        try {
            if (!scanned) {
                scanned = true;
                scan.scan();
            }
            for (int handled = 0; handled < BATCH && worker.runNext(); handled++) {
                // One event at a time.
            }
        } catch (RuntimeException failure) {
            LOG.warn("Subscription email pass interrupted; inspect durable state before retrying. Cause: {}", FailureCause.of(failure));
        }
    }

    Optional<Duration> nextPassIn() {
        return store.nextDue().map(due -> due.compareTo(MINIMUM_REPLAN) < 0 ? MINIMUM_REPLAN : due);
    }

    @Override public void close() {
        if (scheduler != null) scheduler.close();
    }
}
