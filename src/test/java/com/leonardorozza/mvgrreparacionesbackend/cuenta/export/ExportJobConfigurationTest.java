package com.leonardorozza.mvgrreparacionesbackend.cuenta.export;

import com.leonardorozza.mvgrreparacionesbackend.cuenta.reauth.ExportReauthenticationService;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.read.ListAppender;
import ch.qos.logback.core.spi.FilterReply;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.Marker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.util.Base64;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ExportJobConfigurationTest {
    private Logger signalLogger;
    private Level previousLevel;
    private Map<String, String> previousMdc;
    private ListAppender<ILoggingEvent> signals;
    private TurboFilter rejectingFilter;

    @BeforeEach void captureSignals() {
        previousMdc = MDC.getCopyOfContextMap();
        signalLogger = (Logger) LoggerFactory.getLogger(ExportJobConfiguration.class);
        previousLevel = signalLogger.getLevel();
        signals = new ListAppender<>() {
            @Override protected void append(ILoggingEvent event) {
                event.prepareForDeferredProcessing();
                super.append(event);
            }
        };
        signals.setContext(signalLogger.getLoggerContext());
        signals.start();
        signalLogger.setLevel(Level.WARN);
        signalLogger.addAppender(signals);
    }

    @AfterEach void restoreLogging() {
        if (rejectingFilter != null) signalLogger.getLoggerContext().getTurboFilterList().remove(rejectingFilter);
        signalLogger.detachAppender(signals);
        signals.stop();
        signalLogger.setLevel(previousLevel);
        MDC.clear();
        if (previousMdc != null) MDC.setContextMap(previousMdc);
    }

    @Test void unexpectedFailureEmitsOneStaticSignalAndNextPassContinues() {
        var service = mock(ExportJobService.class);
        when(service.runNext()).thenAnswer(invocation -> {
            assertThat(MDC.get("synthetic-secret")).isEqualTo("private-token");
            throw new IllegalStateException("private@example.invalid", new IllegalArgumentException("provider-secret"));
        }).thenReturn(false);
        MDC.put("synthetic-secret", "private-token");
        var permit = new ExportWorkPermit();
        try (var worker = new ExportJobConfiguration.Worker(service, permit)) {
            assertThatCode(worker::runPass).doesNotThrowAnyException();
            assertThat(MDC.get("synthetic-secret")).isEqualTo("private-token");
            worker.runPass();
            verify(service, times(2)).runNext();
            verifyNoMoreInteractions(service);
            assertThat(signals.list).hasSize(1).allSatisfy(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.WARN);
                assertThat(event.getFormattedMessage())
                        .startsWith("EXPORT_JOB_WORKER_UNEXPECTED_FAILURE: IllegalStateException < IllegalArgumentException en ")
                        .doesNotContain("private@example.invalid", "provider-secret", "private-token");
                assertThat(event.getThrowableProxy()).isNull();
                assertThat(event.getMDCPropertyMap()).isEmpty();
            });
        }
    }

    @Test void failedEmissionRestoresContextAndDoesNotPreventAnotherPass() {
        var service = mock(ExportJobService.class);
        when(service.runNext()).thenThrow(new IllegalStateException("private-provider-message"));
        var attempts = new java.util.concurrent.atomic.AtomicInteger();
        rejectingFilter = new TurboFilter() {
            @Override public FilterReply decide(Marker marker, Logger logger, Level level,
                    String format, Object[] params, Throwable failure) {
                if (logger == signalLogger) {
                    attempts.incrementAndGet();
                    assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
                    throw new IllegalStateException("synthetic logging failure");
                }
                return FilterReply.NEUTRAL;
            }
        };
        rejectingFilter.start();
        signalLogger.getLoggerContext().addTurboFilter(rejectingFilter);
        MDC.put("synthetic-secret", "private-token");
        var permit = new ExportWorkPermit();
        try (var worker = new ExportJobConfiguration.Worker(service, permit)) {
            assertThatCode(worker::runPass).doesNotThrowAnyException();
            assertThatCode(worker::runPass).doesNotThrowAnyException();
            assertThat(attempts.get()).isEqualTo(2);
            assertThat(MDC.get("synthetic-secret")).isEqualTo("private-token");
            verify(service, times(2)).runNext();
            try (var lease = permit.tryAcquire()) { assertThat(lease).isNotNull(); }
        }
    }

    private final ApplicationContextRunner runner=new ApplicationContextRunner().withUserConfiguration(ExportJobConfiguration.class);
    @Test void absentFlagCreatesNoJobWorkerOrKeyring() {
        runner.run(context->{
            assertThat(context).hasNotFailed().doesNotHaveBean(ExportJobService.class).doesNotHaveBean(ExportArtifactCodec.class);
            assertThat(context).doesNotHaveBean(ExportJobConfiguration.Worker.class);
        });
    }
    @Test void disabledFlagDoesNotReadInvalidUnusedKeys() {
        runner.withPropertyValues("exports.jobs.enabled=false","exports.jobs.keys.v1=not-a-key")
                .run(context->assertThat(context).hasNotFailed().doesNotHaveBean(ExportJobService.class));
    }
    @ParameterizedTest @ValueSource(strings={"TRUE","yes","1",""})
    void malformedEnableFlagCannotSilentlyChooseBehavior(String value) {
        runner.withPropertyValues("exports.jobs.enabled="+value).run(context->assertThat(context).hasFailed());
    }
    @Test void enabledWithoutDedicatedKeysCannotStart() {
        dependencies(mock(JdbcTemplate.class)).withPropertyValues("exports.jobs.enabled=true")
                .run(context->assertThat(context).hasFailed());
    }
    @Test void validOptInWiresWorkerWithoutRunningAnImmediateJob() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        dependencies(jdbc).withPropertyValues("exports.jobs.enabled=true", "exports.jobs.active-key-version=1",
                "exports.jobs.key-versions=1","exports.jobs.keys.v1="+Base64.getEncoder().encodeToString(new byte[32]))
                .run(context->{
                    assertThat(context).hasNotFailed().hasSingleBean(ExportJobService.class).hasSingleBean(ExportJobConfiguration.Worker.class);
                    verify(jdbc).afterPropertiesSet(); verifyNoMoreInteractions(jdbc);
                });
    }
    @ParameterizedTest @ValueSource(booleans = {false, true})
    void workerDoesNotLoadAnArtifactWhileTheHttpResponseOwnsCapacity(boolean workAvailable) {
        var permit=new ExportWorkPermit();
        var jobs=mock(ExportJobService.class);
        when(jobs.runNext()).thenReturn(workAvailable);
        try(var worker=new ExportJobConfiguration.Worker(jobs,permit)) {
            var download=permit.tryAcquire();
            assertThat(download).isNotNull();
            worker.runPass(); verifyNoInteractions(jobs);
            assertThat(signals.list).isEmpty();
            download.close(); download.close();
            worker.runPass(); verify(jobs).runNext();
            assertThat(signals.list).isEmpty();
            try(var next=permit.tryAcquire()) {
                assertThat(next).isNotNull(); assertThat(permit.tryAcquire()).isNull();
            }
        }
    }
    @Test void failedWorkerReleasesCapacityForTheNextDownload() {
        var permit=new ExportWorkPermit(); var jobs=mock(ExportJobService.class);
        when(jobs.runNext()).thenThrow(new IllegalStateException("synthetic worker failure"));
        try(var worker=new ExportJobConfiguration.Worker(jobs,permit)) {
            worker.runPass(); verify(jobs).runNext();
            try(var download=permit.tryAcquire()) { assertThat(download).isNotNull(); }
        }
    }
    @Test void aRequestRunsAPassWithoutWaitingForTheStartupOne() {
        var jobs=mock(ExportJobService.class); when(jobs.nextPassIn()).thenReturn(java.util.Optional.empty());
        try(var worker=new ExportJobConfiguration.Worker(jobs,new ExportWorkPermit())) {
            worker.signal();
            verify(jobs,timeout(2_000)).nextPassIn();
            verify(jobs).runNext();
        }
    }
    @Test void anIdleWorkerSchedulesNothingSoTheServiceCanSleep() {
        var jobs=mock(ExportJobService.class); when(jobs.nextPassIn()).thenReturn(java.util.Optional.empty());
        try(var worker=new ExportJobConfiguration.Worker(jobs,new ExportWorkPermit())) {
            assertThat(worker.hasPlannedPass()).isTrue();
            worker.signal();
            verify(jobs,timeout(2_000)).nextPassIn();
            org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(2)).until(()->!worker.hasPlannedPass());
        }
    }
    @Test void pendingWorkPlansAnotherPassUntilNothingIsLeft() {
        var jobs=mock(ExportJobService.class);
        when(jobs.nextPassIn()).thenReturn(java.util.Optional.of(java.time.Duration.ofMillis(20)),java.util.Optional.empty());
        try(var worker=new ExportJobConfiguration.Worker(jobs,new ExportWorkPermit())) {
            worker.signal();
            // Wait on nextPassIn: runNext is synchronized, so a timed verification on it would block the worker itself.
            verify(jobs,timeout(2_000).times(2)).nextPassIn();
            verify(jobs,times(2)).runNext();
        }
    }
    @Test void aFailedPlanningQueryIsRetriedInsteadOfAbandoningTheJob() {
        var jobs=mock(ExportJobService.class); when(jobs.nextPassIn()).thenThrow(new IllegalStateException("synthetic database failure"));
        try(var worker=new ExportJobConfiguration.Worker(jobs,new ExportWorkPermit())) {
            worker.signal();
            verify(jobs,timeout(2_000)).nextPassIn();
            org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(2)).until(worker::hasPlannedPass);
        }
    }
    @Test void aSignalAfterShutdownNeverBreaksTheCommittedRequest() {
        var worker=new ExportJobConfiguration.Worker(mock(ExportJobService.class),new ExportWorkPermit());
        worker.close();
        assertThatCode(worker::signal).doesNotThrowAnyException();
    }
    private ApplicationContextRunner dependencies(JdbcTemplate jdbc) {
        return runner.withBean(ExportWorkPermit.class,ExportWorkPermit::new).withBean(JdbcTemplate.class,()->jdbc)
                .withBean(PlatformTransactionManager.class,()->mock(PlatformTransactionManager.class))
                .withBean(ExportReauthenticationService.class,()->mock(ExportReauthenticationService.class))
                .withBean(WorkshopExportSnapshotService.class,()->mock(WorkshopExportSnapshotService.class));
    }
}
