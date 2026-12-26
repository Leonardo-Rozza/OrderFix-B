package com.leonardorozza.mvgrreparacionesbackend.observability;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.UnsynchronizedAppenderBase;
import io.sentry.Sentry;
import io.sentry.SentryOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Tells Sentry about the errors of the log. Without {@code SENTRY_DSN} it does nothing. It listens to the log because that is
 * where every failure already arrives, also those of the scheduled jobs, with its support code and without private data.
 */
@Component
public class FailureReporter implements DisposableBean {

    private static final Logger LOG = LoggerFactory.getLogger(FailureReporter.class);

    private final boolean testFailure;
    private final SentryAppender appender = new SentryAppender();
    private boolean connected;

    public FailureReporter(@Value("${app.sentry.dsn:}") String dsn, @Value("${app.version:}") String commit,
            @Value("${app.sentry.environment:local}") String environment,
            @Value("${app.sentry.test-failure:false}") boolean testFailure) {
        this.testFailure = testFailure;
        if (dsn.isBlank()) return;
        try {
            Sentry.init(options(dsn.strip(), JsonLogFormatter.version(commit), environment));
        } catch (RuntimeException invalid) {
            // The server works without Sentry. The message of the library repeats the address, so it is left out.
            LOG.warn("Sentry queda apagado: SENTRY_DSN no es una dirección válida ({}).", invalid.getClass().getSimpleName());
            Sentry.close();
            return;
        }
        ch.qos.logback.classic.Logger root = root();
        appender.setContext(root.getLoggerContext());
        appender.start();
        root.addAppender(appender);
        connected = true;
        LOG.info("Los errores se informan a Sentry (entorno {}).", environment);
    }

    private static SentryOptions options(String dsn, String version, String environment) {
        var options = new SentryOptions();
        options.setDsn(dsn);
        options.setRelease("ordenfix-api@" + version);
        options.setEnvironment(environment);
        // Everything that the library could add by itself stays off: only FailureReport decides what leaves.
        options.setSendDefaultPii(false);
        options.setAttachServerName(false);
        options.setAttachStacktrace(false);
        options.setAttachThreads(false);
        options.setEnableUncaughtExceptionHandler(false);
        options.setEnableAutoSessionTracking(false);
        options.setMaxBreadcrumbs(0);
        options.setEnableShutdownHook(false); // Spring closes it.
        return options;
    }

    /** {@code SENTRY_TEST_FAILURE=true} sends one failure on each start, to check the connection. */
    @EventListener(ApplicationReadyEvent.class)
    public void sendTestFailure() {
        if (testFailure && connected)
            LOG.error("Prueba de Sentry: no hay ninguna falla. Quitar SENTRY_TEST_FAILURE.", new IllegalStateException());
    }

    @Override
    public void destroy() {
        if (!connected) return;
        connected = false;
        root().detachAppender(appender);
        appender.stop();
        Sentry.close();
    }

    private static ch.qos.logback.classic.Logger root() {
        return (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
    }

    /** The library keeps the events in a short queue and sends them from its own thread: a slow Sentry does not slow a request. */
    private static final class SentryAppender extends UnsynchronizedAppenderBase<ILoggingEvent> {

        private final ReportBudget budget = new ReportBudget();

        @Override protected void append(ILoggingEvent line) {
            if (FailureReport.deserves(line) && budget.allows(FailureReport.kind(line), System.currentTimeMillis()))
                Sentry.captureEvent(FailureReport.of(line));
        }
    }
}
