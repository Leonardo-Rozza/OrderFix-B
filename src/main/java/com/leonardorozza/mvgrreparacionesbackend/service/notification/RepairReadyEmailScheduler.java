package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Objects;

/** Opt-in timer only; durable delivery decisions remain in the worker and store. */
@Component
@Conditional(RepairReadyEmailScheduler.Enabled.class)
public final class RepairReadyEmailScheduler implements SchedulingConfigurer {
    private static final Logger LOG = LoggerFactory.getLogger(RepairReadyEmailScheduler.class);
    static final String DELAY_PROPERTY = "ordenfix.reparaciones.email.scheduler-delay-ms";
    private final RepairReadyEmailWorker worker;
    private final Duration delay;

    public RepairReadyEmailScheduler(RepairReadyEmailWorker worker, Environment environment) {
        this.delay = readDelay(environment);
        this.worker = Objects.requireNonNull(worker);
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(new FixedDelayTask(this::tick, delay, delay));
    }

    public void tick() {
        try {
            worker.runNext();
        } catch (RuntimeException unavailable) {
            LOG.warn("Repair-ready email tick interrupted; inspect durable state before retrying. Cause: {}",
                    FailureCause.of(unavailable));
        }
    }

    private static Duration readDelay(Environment environment) {
        try {
            long milliseconds = Long.parseLong(environment.getProperty(DELAY_PROPERTY, "30000"));
            if (milliseconds > 0) {
                return Duration.ofMillis(milliseconds);
            }
        } catch (RuntimeException invalid) {
            // Configuration failures must not retain the raw property value or cause.
        }
        throw new IllegalStateException("Repair-ready email scheduler delay must be a positive integer in milliseconds.");
    }

    static final class Enabled implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            try {
                Environment environment = context.getEnvironment();
                return "true".equalsIgnoreCase(environment.getProperty(
                        "ordenfix.reparaciones.email.scheduler-enabled", "false"))
                        && "true".equalsIgnoreCase(environment.getProperty(
                        "ordenfix.reparaciones.email.enabled", "false"))
                        && "true".equalsIgnoreCase(environment.getProperty(
                        "ordenfix.reparaciones.email.delivery-enabled", "false"))
                        && "true".equalsIgnoreCase(environment.getProperty("mail.enabled", "false"))
                        && "false".equals(environment.getProperty("ordenfix.recovery.quarantine", "false"));
            } catch (RuntimeException unresolved) {
                return false;
            }
        }
    }
}
