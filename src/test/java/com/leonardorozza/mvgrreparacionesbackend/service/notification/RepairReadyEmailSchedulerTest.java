package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RepairReadyEmailSchedulerTest {
    @Test
    void constructionAndRegistrationDoNotDispatchAndInstallOneThirtySecondTask() {
        var worker = mock(RepairReadyEmailWorker.class);
        var scheduler = new RepairReadyEmailScheduler(worker, new MockEnvironment());
        var registrar = new ScheduledTaskRegistrar();
        try {
            scheduler.configureTasks(registrar);
            assertThat(registrar.getFixedDelayTaskList()).hasSize(1).allSatisfy(task -> {
                assertThat(task.getIntervalDuration()).isEqualTo(Duration.ofSeconds(30));
                assertThat(task.getInitialDelayDuration()).isEqualTo(Duration.ofSeconds(30));
            });
            assertThat(registrar.getFixedRateTaskList()).isEmpty();
            assertThat(registrar.getCronTaskList()).isEmpty();
            verifyNoInteractions(worker);
        } finally {
            registrar.destroy();
        }
    }

    @Test
    void configuredMillisecondsApplyToInitialAndCompletionBasedDelay() {
        var worker = mock(RepairReadyEmailWorker.class);
        var environment = new MockEnvironment().withProperty(RepairReadyEmailScheduler.DELAY_PROPERTY, "1250");
        var registrar = new ScheduledTaskRegistrar();
        try {
            new RepairReadyEmailScheduler(worker, environment).configureTasks(registrar);
            assertThat(registrar.getFixedDelayTaskList()).hasSize(1).allSatisfy(task -> {
                assertThat(task.getIntervalDuration()).isEqualTo(Duration.ofMillis(1250));
                assertThat(task.getInitialDelayDuration()).isEqualTo(Duration.ofMillis(1250));
            });
            verifyNoInteractions(worker);
        } finally {
            registrar.destroy();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void eachTickInvokesTheWorkerOnceRegardlessOfItsResult(boolean handled) {
        var worker = mock(RepairReadyEmailWorker.class);
        when(worker.runNext()).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return handled;
        });
        var scheduler = new RepairReadyEmailScheduler(worker, new MockEnvironment());
        scheduler.tick();
        verify(worker).runNext();
        verifyNoMoreInteractions(worker);
        scheduler.tick();
        verify(worker, times(2)).runNext();
        verifyNoMoreInteractions(worker);
    }

    @Test
    void theRegisteredRunnableUsesTheSameSingleAttemptBoundary() {
        var worker = mock(RepairReadyEmailWorker.class);
        when(worker.runNext()).thenReturn(true);
        var registrar = new ScheduledTaskRegistrar();
        try {
            new RepairReadyEmailScheduler(worker, new MockEnvironment()).configureTasks(registrar);
            registrar.getFixedDelayTaskList().getFirst().getRunnable().run();
            verify(worker).runNext();
            verifyNoMoreInteractions(worker);
        } finally {
            registrar.destroy();
        }
    }

    @Test
    void runtimeFailuresProduceOnlyOneConstantWarningPerTickAndAllowTheNextTick() {
        var worker = mock(RepairReadyEmailWorker.class);
        String privateMessage = "private@example.invalid / tracking-private / SELECT tenant_id / smtp-private";
        when(worker.runNext())
                .thenThrow(new IllegalStateException(privateMessage, new IllegalArgumentException("cause-private")))
                .thenThrow(new IllegalArgumentException("another-private-value"))
                .thenReturn(false);
        var scheduler = new RepairReadyEmailScheduler(worker, new MockEnvironment());
        var logger = (Logger) LoggerFactory.getLogger(RepairReadyEmailScheduler.class);
        var previousLevel = logger.getLevel();
        var appender = new ListAppender<ILoggingEvent>();
        appender.setContext(logger.getLoggerContext());
        appender.start();
        logger.setLevel(Level.WARN);
        logger.addAppender(appender);
        try {
            assertThatCode(scheduler::tick).doesNotThrowAnyException();
            verify(worker).runNext();
            assertThatCode(scheduler::tick).doesNotThrowAnyException();
            verify(worker, times(2)).runNext();
            assertThatCode(scheduler::tick).doesNotThrowAnyException();
            verify(worker, times(3)).runNext();
            verifyNoMoreInteractions(worker);
            assertThat(appender.list).hasSize(2).allSatisfy(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.WARN);
                assertThat(event.getThrowableProxy()).isNull();
                assertThat(event.getArgumentArray()).isNullOrEmpty();
                assertThat(event.getFormattedMessage()).isEqualTo(
                        "Repair-ready email tick interrupted; inspect durable state before retrying.");
                assertThat(event.getFormattedMessage()).doesNotContain(privateMessage,
                        "private@example.invalid", "tracking-private", "smtp-private", "cause-private",
                        "another-private-value", "IllegalStateException", "IllegalArgumentException");
            });
        } finally {
            logger.detachAppender(appender);
            appender.stop();
            logger.setLevel(previousLevel);
        }
    }

    @Test
    void theApplicationBoundaryDoesNotCatchFatalErrors() {
        var worker = mock(RepairReadyEmailWorker.class);
        var failure = new AssertionError("synthetic fatal failure");
        when(worker.runNext()).thenThrow(failure);
        var scheduler = new RepairReadyEmailScheduler(worker, new MockEnvironment());
        assertThatThrownBy(scheduler::tick).isSameAs(failure);
        verify(worker).runNext();
        verifyNoMoreInteractions(worker);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "", "not-an-integer", "9223372036854775808", "${missing-delay}"})
    void invalidDelaysFailWithAFixedMessageAndNoRawCause(String value) {
        var worker = mock(RepairReadyEmailWorker.class);
        var environment = new MockEnvironment().withProperty(RepairReadyEmailScheduler.DELAY_PROPERTY, value);
        assertThatThrownBy(() -> new RepairReadyEmailScheduler(worker, environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Repair-ready email scheduler delay must be a positive integer in milliseconds.")
                .hasNoCause();
        verifyNoInteractions(worker);
    }

    @Test
    void delayResolutionFailureNeverRetainsTheExceptionOrDispatches() {
        var environment = mock(Environment.class);
        var worker = mock(RepairReadyEmailWorker.class);
        when(environment.getProperty(RepairReadyEmailScheduler.DELAY_PROPERTY, "30000"))
                .thenThrow(new IllegalStateException("private-property-value"));
        assertThatThrownBy(() -> new RepairReadyEmailScheduler(worker, environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Repair-ready email scheduler delay must be a positive integer in milliseconds.")
                .hasNoCause();
        verifyNoInteractions(worker);
    }
}
