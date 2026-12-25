package com.leonardorozza.mvgrreparacionesbackend.shared;

import com.leonardorozza.mvgrreparacionesbackend.observability.HiddenFailure;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Runs a pass on demand on its own thread, keeping a single planned pass. It never polls while idle, because any
 * outbound traffic keeps the hosting service awake. The startup pass recovers what a restart interrupted.
 */
public final class OnDemandWorker implements AutoCloseable {
    private final ScheduledExecutorService executor;
    private final Duration planningRetry;
    private final Runnable pass;
    private final Supplier<Optional<Duration>> next;
    private ScheduledFuture<?> planned;

    /** The pass handles its own failures; a failure asking for the next one is retried after {@code planningRetry}. */
    public OnDemandWorker(String threadName, Duration startupDelay, Duration planningRetry,
            Runnable pass, Supplier<Optional<Duration>> next) {
        this.planningRetry = planningRetry;
        this.pass = pass;
        this.next = next;
        this.executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, threadName);
            thread.setDaemon(true);
            return thread;
        });
        planWithin(startupDelay);
    }

    public synchronized boolean hasPlannedPass() { return planned != null; }

    /** Keeps a single planned pass: the earliest one asked for. */
    public synchronized void planWithin(Duration delay) {
        if (executor.isShutdown()) return;
        if (planned != null) {
            if (planned.getDelay(TimeUnit.MILLISECONDS) <= delay.toMillis()) return;
            planned.cancel(false);
        }
        planned = executor.schedule(this::runAndPlan, delay.toMillis(), TimeUnit.MILLISECONDS);
    }

    private void runAndPlan() {
        // Cleared before the pass, so a request that arrives meanwhile plans its own.
        synchronized (this) { planned = null; }
        pass.run();
        try { next.get().ifPresent(this::planWithin); }
        catch (RuntimeException failure) {
            HiddenFailure.note("Planear la próxima pasada", failure);
            planWithin(planningRetry);
        }
    }

    @Override public synchronized void close() { executor.shutdownNow(); }
}
