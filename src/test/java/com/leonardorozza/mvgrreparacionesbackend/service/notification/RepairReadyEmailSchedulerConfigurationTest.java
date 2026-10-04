package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;

class RepairReadyEmailSchedulerConfigurationTest {
    private static final String TIMER = "ordenfix.reparaciones.email.scheduler-enabled";
    private static final String CAPTURE = "ordenfix.reparaciones.email.enabled";
    private static final String DELIVERY = "ordenfix.reparaciones.email.delivery-enabled";
    private static final String MAIL = "mail.enabled";
    private static final String QUARANTINE = "ordenfix.recovery.quarantine";
    private static final String DELAY = "ordenfix.reparaciones.email.scheduler-delay-ms";
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ScheduledFixture.class);

    @Test
    void enabledFlagsRegisterTheRepairEmailScheduler() {
        var worker = mock(RepairReadyEmailWorker.class);
        enabled().withBean(RepairReadyEmailWorker.class, () -> worker).run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(RepairReadyEmailScheduler.class);
            assertThat(context.getBean(ScheduledAnnotationBeanPostProcessor.class).getScheduledTasks())
                    .hasSize(1).allSatisfy(scheduled -> {
                        assertThat(scheduled.getTask()).isInstanceOf(FixedDelayTask.class);
                        var task = (FixedDelayTask) scheduled.getTask();
                        assertThat(task.getInitialDelayDuration()).isEqualTo(Duration.ofSeconds(30));
                        assertThat(task.getIntervalDuration()).isEqualTo(Duration.ofSeconds(30));
                    });
            verifyNoInteractions(worker);
        });
    }

    @Test
    void defaultsRequireNeitherWorkerNorDelayResolution() {
        runner.withPropertyValues(DELAY + "=${unresolved-disabled-delay}").run(context -> {
            assertThat(context).hasNotFailed().doesNotHaveBean(RepairReadyEmailScheduler.class);
            assertThat(context.getBean(ScheduledAnnotationBeanPostProcessor.class).getScheduledTasks()).isEmpty();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {TIMER, CAPTURE, DELIVERY, MAIL})
    void eachMissingGatePreventsRegistrationWithoutWorkerOrDelay(String gate) {
        var flags = new ArrayList<>(enabledProperties());
        flags.remove(gate + "=true");
        flags.add(DELAY + "=${unresolved-disabled-delay}");
        runner.withPropertyValues(flags.toArray(String[]::new)).run(context -> {
            assertThat(context).hasNotFailed().doesNotHaveBean(RepairReadyEmailScheduler.class);
            assertThat(context.getBean(ScheduledAnnotationBeanPostProcessor.class).getScheduledTasks()).isEmpty();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {TIMER, CAPTURE, DELIVERY, MAIL})
    void eachDisabledOrMalformedGateAvoidsLazyWorkerTransportAndDelay(String gate) {
        for (String value : new String[]{"false", "", "yes", "1", "${unresolved-gate}"}) {
            var constructions = new AtomicInteger();
            var flags = new ArrayList<>(enabledProperties());
            flags.remove(gate + "=true");
            flags.add(gate + "=" + value);
            flags.add(DELAY + "=${unresolved-disabled-delay}");
            runner.withBean(RepairReadyEmailWorker.class, () -> {
                        constructions.incrementAndGet();
                        return mock(RepairReadyEmailWorker.class);
                    }, definition -> definition.setLazyInit(true))
                    .withBean(RepairReadyEmailTransport.class, () -> {
                        constructions.incrementAndGet();
                        return mock(RepairReadyEmailTransport.class);
                    }, definition -> definition.setLazyInit(true))
                    .withPropertyValues(flags.toArray(String[]::new)).run(context -> {
                        assertThat(context).hasNotFailed().doesNotHaveBean(RepairReadyEmailScheduler.class);
                        assertThat(constructions).hasValue(0);
                        assertThat(context.getBean(ScheduledAnnotationBeanPostProcessor.class).getScheduledTasks()).isEmpty();
                    });
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "FALSE", "", " false", "false ", "unknown", "${unresolved-quarantine}"})
    void quarantineRequiresTheExactLiteralFalse(String marker) {
        var flags = new ArrayList<>(enabledProperties());
        flags.remove(QUARANTINE + "=false");
        flags.add(DELAY + "=${unresolved-disabled-delay}");
        runner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                        new MapPropertySource("raw-quarantine", Map.of(QUARANTINE, marker))))
                .withPropertyValues(flags.toArray(String[]::new)).run(context ->
                assertThat(context).hasNotFailed().doesNotHaveBean(RepairReadyEmailScheduler.class));
    }

    @Test
    void absentQuarantineUsesTheExistingSafeFalseDefault() {
        var flags = new ArrayList<>(enabledProperties());
        flags.remove(QUARANTINE + "=false");
        runner.withBean(RepairReadyEmailWorker.class, () -> mock(RepairReadyEmailWorker.class))
                .withPropertyValues(flags.toArray(String[]::new)).run(context ->
                        assertThat(context).hasNotFailed().hasSingleBean(RepairReadyEmailScheduler.class));
    }

    @Test
    void throwingPropertySourceFailsClosedBeforeResolvingDependencies() {
        runner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                        new PropertySource<>("synthetic-gate-failure") {
                            @Override
                            public Object getProperty(String name) {
                                if (TIMER.equals(name)) throw new IllegalStateException("private-resolution-value");
                                return null;
                            }
                        }))
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(RepairReadyEmailScheduler.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "", "not-an-integer", "9223372036854775808", "${unresolved-delay}"})
    void invalidEnabledDelayCannotRegisterAnUnboundedTask(String value) {
        var worker = mock(RepairReadyEmailWorker.class);
        enabled().withBean(RepairReadyEmailWorker.class, () -> worker)
                .withPropertyValues(DELAY + "=" + value).run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasRootCauseMessage(
                            "Repair-ready email scheduler delay must be a positive integer in milliseconds.");
                    verifyNoInteractions(worker);
                });
    }

    @Test
    void realScheduledRuntimeContinuesAfterFailureAndClosesItsExecutor() {
        var worker = mock(RepairReadyEmailWorker.class);
        var calls = new AtomicInteger();
        var secondTick = new CountDownLatch(1);
        var firstEndedAt = new AtomicLong();
        var secondStartedAt = new AtomicLong();
        var executor = new AtomicReference<ScheduledExecutorService>();
        when(worker.runNext()).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            if (calls.incrementAndGet() == 1) {
                firstEndedAt.set(System.nanoTime());
                throw new IllegalStateException("private-runtime-failure");
            }
            secondStartedAt.compareAndSet(0, System.nanoTime());
            secondTick.countDown();
            return false;
        });
        enabled().withBean(RepairReadyEmailWorker.class, () -> worker)
                .withPropertyValues(DELAY + "=60").run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(RepairReadyEmailScheduler.class);
                    executor.set(context.getBean(ThreadPoolTaskScheduler.class).getScheduledExecutor());
                    assertThat(secondTick.await(5, TimeUnit.SECONDS)).isTrue();
                    assertThat(secondStartedAt.get() - firstEndedAt.get()).isGreaterThanOrEqualTo(
                            TimeUnit.MILLISECONDS.toNanos(60));
                    assertThat(calls.get()).isGreaterThanOrEqualTo(2);
                });
        await().atMost(Duration.ofSeconds(5)).until(() -> executor.get().isTerminated());
    }

    @Test
    void aBlockedTickCannotOverlapEvenWhenAnotherPoolThreadIsAvailable() {
        var worker = mock(RepairReadyEmailWorker.class);
        var firstEntered = new CountDownLatch(1);
        var releaseFirst = new CountDownLatch(1);
        var secondEntered = new CountDownLatch(1);
        var otherThreadAvailable = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var active = new AtomicInteger();
        var maximumActive = new AtomicInteger();
        var firstCompletedAt = new AtomicLong();
        var secondStartedAt = new AtomicLong();
        var executor = new AtomicReference<ScheduledExecutorService>();
        when(worker.runNext()).thenAnswer(call -> {
            maximumActive.accumulateAndGet(active.incrementAndGet(), Math::max);
            try {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                if (calls.incrementAndGet() == 1) {
                    firstEntered.countDown();
                    if (!releaseFirst.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("synthetic fixture timeout");
                    }
                    firstCompletedAt.set(System.nanoTime());
                } else {
                    secondStartedAt.compareAndSet(0, System.nanoTime());
                    secondEntered.countDown();
                }
                return true;
            } finally {
                active.decrementAndGet();
            }
        });
        enabled().withBean(RepairReadyEmailWorker.class, () -> worker)
                .withPropertyValues(DELAY + "=60").run(context -> {
                    assertThat(context).hasNotFailed();
                    var scheduler = context.getBean(ThreadPoolTaskScheduler.class);
                    executor.set(scheduler.getScheduledExecutor());
                    try {
                        assertThat(firstEntered.await(5, TimeUnit.SECONDS)).isTrue();
                        scheduler.execute(otherThreadAvailable::countDown);
                        assertThat(otherThreadAvailable.await(5, TimeUnit.SECONDS)).isTrue();
                        assertThat(secondEntered.await(180, TimeUnit.MILLISECONDS)).isFalse();
                        assertThat(calls).hasValue(1);
                    } finally {
                        releaseFirst.countDown();
                    }
                    assertThat(secondEntered.await(5, TimeUnit.SECONDS)).isTrue();
                    assertThat(maximumActive).hasValue(1);
                    assertThat(secondStartedAt.get() - firstCompletedAt.get()).isGreaterThanOrEqualTo(
                            TimeUnit.MILLISECONDS.toNanos(60));
                });
        await().atMost(Duration.ofSeconds(5)).until(() -> executor.get().isTerminated());
    }

    private ApplicationContextRunner enabled() {
        return runner.withPropertyValues(enabledProperties().toArray(String[]::new));
    }

    private List<String> enabledProperties() {
        return List.of(TIMER + "=true", CAPTURE + "=true", DELIVERY + "=true", MAIL + "=true",
                QUARANTINE + "=false");
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ComponentScan(basePackageClasses = RepairReadyEmailWorker.class, useDefaultFilters = false,
            includeFilters = @ComponentScan.Filter(type = FilterType.REGEX,
                    pattern = "com\\.leonardorozza\\.mvgrreparacionesbackend\\.service\\.notification\\.RepairReadyEmailScheduler"))
    static class ScheduledFixture {
        @Bean
        ThreadPoolTaskScheduler taskScheduler() {
            var scheduler = new ThreadPoolTaskScheduler();
            scheduler.setThreadNamePrefix("repair-email-scheduler-test-" + UUID.randomUUID() + "-");
            scheduler.setPoolSize(2);
            scheduler.setAwaitTerminationSeconds(5);
            return scheduler;
        }
    }
}
