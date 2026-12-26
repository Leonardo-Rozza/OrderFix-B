package com.leonardorozza.mvgrreparacionesbackend.observability;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.classic.spi.ThrowableProxy;
import io.sentry.SentryEvent;
import io.sentry.SentryLevel;
import io.sentry.protocol.Message;
import io.sentry.protocol.SentryException;
import io.sentry.protocol.SentryStackFrame;
import io.sentry.protocol.SentryStackTrace;
import io.sentry.protocol.User;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.regex.Pattern;

/**
 * What Sentry receives of a line of the log. It is written field by field with the filters of the log, instead of cleaning what
 * the library collects: a new field of the library can never carry a customer's data.
 */
final class FailureReport {

    private static final int CAUSES = 6;
    private static final int FRAMES = 60;
    /** Words with a digit are identifiers or line numbers; an answer code ({@code status=401}, {@code [23505]}) is part of the problem. */
    private static final Pattern IDENTIFIER = Pattern.compile("(?<![\\w-])(?<!status=)(?<!\\[)(?=[\\w-]*\\d)[\\w-]+");

    private FailureReport() { }

    /**
     * An {@code error} is what somebody has to look at. A library is heard only when it brings an exception: Hibernate also
     * writes as an error the duplicate that the application answers well.
     */
    static boolean deserves(ILoggingEvent line) {
        return line.getLevel().isGreaterOrEqual(Level.ERROR) && !line.getLoggerName().startsWith("io.sentry")
                && (line.getThrowableProxy() != null || line.getLoggerName().startsWith(FailureCause.OWN_CODE));
    }

    /** The same problem gives the same text, whatever workshop or payment it happened to. */
    static String kind(ILoggingEvent line) {
        String cause = line.getThrowableProxy() instanceof ThrowableProxy real ? FailureCause.of(real.getThrowable()) : "";
        return line.getLoggerName() + '|' + IDENTIFIER.matcher(text(line)).replaceAll("#") + '|' + cause;
    }

    static SentryEvent of(ILoggingEvent line) {
        var event = new SentryEvent(new Date(line.getTimeStamp()));
        event.setLevel(SentryLevel.ERROR);
        event.setLogger(line.getLoggerName());
        var message = new Message();
        message.setFormatted(text(line));
        event.setMessage(message);
        // With an exception Sentry groups by the place in the code.
        if (line.getThrowableProxy() == null) event.setFingerprints(List.of(kind(line)));
        else event.setExceptions(exceptions(line.getThrowableProxy()));
        var context = line.getMDCPropertyMap();
        for (String key : LogContext.KEYS) if (context.get(key) != null) event.setTag(key, context.get(key));
        if (context.get(LogContext.WORKSHOP) != null) {
            var workshop = new User();
            workshop.setId("taller-" + context.get(LogContext.WORKSHOP)); // Sentry counts how many are affected.
            event.setUser(workshop);
        }
        return event;
    }

    private static String text(ILoggingEvent line) { return LogRedactor.redact(line.getFormattedMessage()); }

    /** Sentry reads the original cause first. */
    private static List<SentryException> exceptions(IThrowableProxy failure) {
        var chain = new ArrayList<SentryException>();
        for (IThrowableProxy current = failure; current != null && chain.size() < CAUSES; current = current.getCause()) {
            String type = current.getClassName();
            var exception = new SentryException();
            exception.setType(type.substring(type.lastIndexOf('.') + 1));
            exception.setModule(type.substring(0, Math.max(0, type.lastIndexOf('.'))));
            exception.setValue(value(current));
            exception.setStacktrace(new SentryStackTrace(frames(current.getStackTraceElementProxyArray())));
            chain.addFirst(exception);
        }
        return chain;
    }

    private static String value(IThrowableProxy failure) {
        if (JsonLogFormatter.describesCode(failure.getClassName()) && failure.getMessage() != null)
            return LogRedactor.redact(failure.getMessage());
        String detail = failure instanceof ThrowableProxy real ? FailureCause.detail(real.getThrowable()) : "";
        return detail.isEmpty() ? null : detail;
    }

    /** Sentry reads the place of the failure last. */
    private static List<SentryStackFrame> frames(StackTraceElementProxy[] trace) {
        var frames = new ArrayList<SentryStackFrame>();
        if (trace == null) return frames;
        for (int index = 0; index < Math.min(trace.length, FRAMES); index++) {
            StackTraceElement element = trace[index].getStackTraceElement();
            var frame = new SentryStackFrame();
            frame.setModule(element.getClassName());
            frame.setFunction(element.getMethodName());
            frame.setFilename(element.getFileName());
            if (element.getLineNumber() >= 0) frame.setLineno(element.getLineNumber());
            frame.setInApp(FailureCause.isOwnCode(element));
            frames.addFirst(frame);
        }
        return frames;
    }
}
