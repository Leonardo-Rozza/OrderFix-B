package com.leonardorozza.mvgrreparacionesbackend.photos;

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
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PrivatePhotoConfigurationTest {
    private Logger signalLogger;
    private Level previousLevel;
    private Map<String, String> previousMdc;
    private ListAppender<ILoggingEvent> signals;
    private TurboFilter rejectingFilter;

    @BeforeEach void captureSignals() {
        previousMdc = MDC.getCopyOfContextMap();
        signalLogger = (Logger) LoggerFactory.getLogger(PrivatePhotoConfiguration.class);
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
        var service = mock(PrivatePhotoService.class);
        when(service.cleanup()).thenAnswer(invocation -> {
            assertThat(MDC.get("synthetic-secret")).isEqualTo("private-token");
            throw new IllegalStateException("private@example.invalid", new IllegalArgumentException("provider-secret"));
        }).thenReturn(0);
        MDC.put("synthetic-secret", "private-token");
        var worker = new PrivatePhotoConfiguration.Cleanup(service);
        assertThatCode(worker::run).doesNotThrowAnyException();
        assertThat(MDC.get("synthetic-secret")).isEqualTo("private-token");
        worker.run();
        verify(service, times(2)).cleanup();
        verifyNoMoreInteractions(service);
        assertThat(signals.list).hasSize(1).allSatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).isEqualTo("PRIVATE_PHOTO_CLEANUP_UNEXPECTED_FAILURE");
            assertThat(event.getThrowableProxy()).isNull();
            assertThat(event.getArgumentArray()).isNullOrEmpty();
            assertThat(event.getMDCPropertyMap()).isEmpty();
        });
    }

    @Test void failedEmissionRestoresContextAndDoesNotPreventAnotherPass() {
        var service = mock(PrivatePhotoService.class);
        when(service.cleanup()).thenThrow(new IllegalStateException("private-provider-message"));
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
        var worker = new PrivatePhotoConfiguration.Cleanup(service);
        assertThatCode(worker::run).doesNotThrowAnyException();
        assertThatCode(worker::run).doesNotThrowAnyException();
        assertThat(attempts.get()).isEqualTo(2);
        assertThat(MDC.get("synthetic-secret")).isEqualTo("private-token");
        verify(service, times(2)).cleanup();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {0, 1})
    void successIsSilentAndConstructionPreservesTheSchedule(int cleaned) throws Exception {
        var service = mock(PrivatePhotoService.class);
        when(service.cleanup()).thenReturn(cleaned);
        var worker = new PrivatePhotoConfiguration.Cleanup(service);
        verifyNoInteractions(service);
        worker.run();
        assertThat(signals.list).isEmpty();
        verify(service).cleanup();
        var schedule = PrivatePhotoConfiguration.Cleanup.class.getDeclaredMethod("run")
                .getAnnotation(org.springframework.scheduling.annotation.Scheduled.class);
        assertThat(schedule.fixedDelay()).isEqualTo(60_000);
        assertThat(schedule.initialDelay()).isEqualTo(60_000);
    }

    private org.springframework.boot.test.context.runner.ApplicationContextRunner runner() {
        return new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withUserConfiguration(PrivatePhotoConfiguration.class)
                .withBean(javax.sql.DataSource.class, () -> mock(javax.sql.DataSource.class))
                .withBean(com.leonardorozza.mvgrreparacionesbackend.photos.storage.PrivatePhotoStorage.class,
                        () -> mock(com.leonardorozza.mvgrreparacionesbackend.photos.storage.PrivatePhotoStorage.class));
    }

    @Test void enabledFlagBuildsThePlainServiceFromTheMainDataSourceWithoutLegalProperties() {
        runner().withPropertyValues("photos.private.enabled=true").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(PrivatePhotoService.class)).isInstanceOf(PrivatePhotoServiceImpl.class);
        });
    }

    @Test void disabledByDefaultBuildsNothing() {
        runner().run(context -> assertThat(context).doesNotHaveBean(PrivatePhotoService.class));
    }

    @Test void anInvalidRetentionPreventsStartupInsteadOfDeletingPhotosEarly() {
        runner().withPropertyValues("photos.private.enabled=true", "photos.private.retention=PT5M")
                .run(context -> assertThat(context).hasFailed());
    }
}
