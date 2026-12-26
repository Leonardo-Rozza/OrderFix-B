package com.leonardorozza.mvgrreparacionesbackend.observability;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.classic.spi.ThrowableProxy;
import org.springframework.boot.json.JsonWriter;
import org.springframework.boot.logging.structured.StructuredLogFormatter;
import org.springframework.core.env.Environment;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * One JSON line per event, with the names Railway reads ({@code level}, {@code message}) and the context of the request.
 * Exception messages are left out unless they can only describe the code: the rest can repeat a row of a customer.
 */
public final class JsonLogFormatter implements StructuredLogFormatter<ILoggingEvent> {

    private static final Set<String> DESCRIBE_CODE = Set.of(
            "java.lang.NullPointerException", "java.lang.ClassCastException", "java.lang.ArithmeticException",
            "java.lang.IndexOutOfBoundsException", "java.lang.ArrayIndexOutOfBoundsException",
            "java.lang.StringIndexOutOfBoundsException", "java.lang.NoClassDefFoundError",
            "java.lang.ClassNotFoundException", "java.lang.OutOfMemoryError",
            "org.hibernate.LazyInitializationException");
    /** Failures of the start: without their text a wrong variable cannot be found. */
    private static final List<String> DESCRIBE_START = List.of("org.springframework.beans.", "org.springframework.boot.",
            "org.springframework.context.", "org.flywaydb.");
    private static final int FIRST_FRAMES = 12;
    private static final int OWN_FRAMES = 25;
    private static final int CAUSES = 6;

    private final String version;
    private final JsonWriter<Map<String, Object>> writer = JsonWriter.<Map<String, Object>>standard().withNewLineAtEnd();

    public JsonLogFormatter(Environment environment) {
        version = version(environment.getProperty("app.version", ""));
    }

    static String version(String commit) {
        return commit.isBlank() ? "local" : commit.length() > 7 ? commit.substring(0, 7) : commit;
    }

    @Override public String format(ILoggingEvent event) {
        try {
            return writer.writeToString(line(event));
        } catch (RuntimeException broken) {
            // Losing the line would hide the problem that somebody is looking for.
            var line = new LinkedHashMap<String, Object>();
            line.put("timestamp", Instant.now().toString());
            line.put("level", level(event));
            line.put("message", "No se pudo escribir un registro: " + FailureCause.of(broken));
            line.put("logger", event.getLoggerName());
            line.put("version", version);
            return writer.writeToString(line);
        }
    }

    private Map<String, Object> line(ILoggingEvent event) {
        var line = new LinkedHashMap<String, Object>();
        line.put("timestamp", Instant.ofEpochMilli(event.getTimeStamp()).toString());
        line.put("level", level(event));
        line.put("message", LogRedactor.redact(event.getFormattedMessage()));
        var context = event.getMDCPropertyMap();
        for (String key : LogContext.KEYS) {
            String value = context == null ? null : context.get(key);
            if (value != null) line.put(key, value);
        }
        if (event.getKeyValuePairs() != null) event.getKeyValuePairs().forEach(pair ->
                line.putIfAbsent(pair.key, pair.value instanceof Number ? pair.value : LogRedactor.redact(String.valueOf(pair.value))));
        IThrowableProxy failure = event.getThrowableProxy();
        if (failure != null) {
            line.put("cause", failure instanceof ThrowableProxy real ? FailureCause.of(real.getThrowable()) : failure.getClassName());
            line.put("stack", stack(failure));
        }
        line.put("logger", event.getLoggerName());
        line.put("thread", event.getThreadName());
        line.put("version", version);
        return line;
    }

    private static String level(ILoggingEvent event) {
        return event.getLevel().toString().toLowerCase(Locale.ROOT);
    }

    private static String stack(IThrowableProxy failure) {
        var text = new StringBuilder();
        int causes = 0;
        for (IThrowableProxy current = failure; current != null && causes < CAUSES; current = current.getCause(), causes++) {
            if (causes > 0) text.append("Caused by: ");
            text.append(current.getClassName());
            if (describesCode(current.getClassName()) && current.getMessage() != null)
                text.append(": ").append(LogRedactor.redact(current.getMessage()));
            text.append('\n');
            frames(text, current.getStackTraceElementProxyArray());
        }
        return text.toString();
    }

    private static void frames(StringBuilder text, StackTraceElementProxy[] frames) {
        if (frames == null) return;
        int own = 0;
        int omitted = 0;
        for (int index = 0; index < frames.length; index++) {
            StackTraceElement frame = frames[index].getStackTraceElement();
            if (index < FIRST_FRAMES || (FailureCause.isOwnCode(frame) && own++ < OWN_FRAMES))
                text.append("  at ").append(frame).append('\n');
            else omitted++;
        }
        if (omitted > 0) text.append("  (").append(omitted).append(" líneas omitidas)\n");
    }

    static boolean describesCode(String type) {
        return DESCRIBE_CODE.contains(type) || DESCRIBE_START.stream().anyMatch(type::startsWith);
    }
}
