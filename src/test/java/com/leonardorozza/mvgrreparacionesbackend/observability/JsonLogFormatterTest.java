package com.leonardorozza.mvgrreparacionesbackend.observability;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.event.KeyValuePair;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.sql.SQLException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JsonLogFormatterTest {

    private final LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
    private final JsonLogFormatter formatter = new JsonLogFormatter(
            new MockEnvironment().withProperty("app.version", "e5871e1c0ffee1234567"));

    @Test void oneLinePerEventWithTheFieldsRailwayReads() {
        var event = event(Level.WARN, "Aviso a {} omitido", null, "juan@example.com");
        event.setMDCPropertyMap(Map.of("supportCode", "K7M2-9QXD", "workshopId", "7", "userId", "3", "other", "private"));
        event.addKeyValuePair(new KeyValuePair("status", 503));

        String line = formatter.format(event);

        assertThat(line).endsWith("\n");
        assertThat(line.strip()).doesNotContain("\n");
        JsonNode json = read(line);
        assertThat(json.get("level").asString()).isEqualTo("warn");
        assertThat(json.get("message").asString()).isEqualTo("Aviso a [email] omitido");
        assertThat(json.get("version").asString()).isEqualTo("e5871e1");
        assertThat(json.get("supportCode").asString()).isEqualTo("K7M2-9QXD");
        assertThat(json.get("workshopId").asString()).isEqualTo("7");
        assertThat(json.get("userId").asString()).isEqualTo("3");
        assertThat(json.get("status").asInt()).isEqualTo(503);
        assertThat(json.get("logger").asString()).isEqualTo("test.Logger");
        assertThat(json.get("timestamp").asString()).endsWith("Z");
        assertThat(line).doesNotContain("private", "\"cause\"", "\"stack\"");
    }

    @Test void aFailureKeepsWhereItHappenedAndLosesWhatItSaid() {
        var failure = new IllegalStateException("El cliente Juan Pérez no existe",
                new SQLException("Key (nombre)=(Juan Pérez)", "23505"));

        JsonNode json = read(formatter.format(event(Level.ERROR, "Error no controlado", failure)));

        assertThat(json.get("cause").asString()).startsWith("IllegalStateException < SQLException[23505] en JsonLogFormatterTest.");
        assertThat(json.get("stack").asString())
                .contains("java.lang.IllegalStateException", "Caused by: java.sql.SQLException", "JsonLogFormatterTest.aFailure")
                .doesNotContain("Juan");
        assertThat(json.toString()).doesNotContain("Juan");
    }

    @Test void messagesThatOnlyDescribeTheCodeStay() {
        String nothing = null;
        NullPointerException failure = null;
        try { nothing.length(); } catch (NullPointerException expected) { failure = expected; }
        assertThat(read(formatter.format(event(Level.ERROR, "x", failure))).get("stack").asString())
                .contains("because \"nothing\" is null");
    }

    @Test void aDeepStackIsCutButKeepsOurCode() {
        var failure = new IllegalStateException("x");
        var frames = new StackTraceElement[2_000];
        java.util.Arrays.fill(frames, new StackTraceElement("org.framework.Proxy", "invoke", "Proxy.java", 1));
        frames[1_500] = new StackTraceElement(FailureCause.OWN_CODE + "ventas.VentaService", "cobrar", "VentaService.java", 42);
        failure.setStackTrace(frames);
        String stack = read(formatter.format(event(Level.ERROR, "x", failure))).get("stack").asString();
        assertThat(stack).contains("VentaService.cobrar", "omitidas").hasSizeLessThan(5_000);
    }

    @Test void aBrokenEventStillLeavesALine() {
        ILoggingEvent broken = mock(ILoggingEvent.class);
        when(broken.getLevel()).thenReturn(Level.ERROR);
        when(broken.getLoggerName()).thenReturn("test.Logger");
        when(broken.getFormattedMessage()).thenThrow(new IllegalStateException("private"));
        JsonNode json = read(formatter.format(broken));
        assertThat(json.get("level").asString()).isEqualTo("error");
        assertThat(json.get("message").asString()).contains("IllegalStateException").doesNotContain("private");
    }

    @Test void withoutAVersionItSaysLocal() {
        var local = new JsonLogFormatter(new MockEnvironment());
        assertThat(read(local.format(event(Level.INFO, "x", null))).get("version").asString()).isEqualTo("local");
    }

    private LoggingEvent event(Level level, String message, Throwable failure, Object... arguments) {
        return new LoggingEvent("fqcn", context.getLogger("test.Logger"), level, message, failure, arguments);
    }

    private static JsonNode read(String line) { return JsonMapper.shared().readTree(line); }
}
