package com.leonardorozza.mvgrreparacionesbackend.observability;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.sentry.Sentry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.GZIPInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/** Reads what really leaves the server: the library writes to a fake Sentry in this machine. */
class FailureReporterTest {

    private static final Logger OWN = LoggerFactory.getLogger(FailureReporterTest.class);
    private static final Logger LIBRARY = LoggerFactory.getLogger("org.hibernate.engine.jdbc.spi.SqlExceptionHelper");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final List<String> received = new CopyOnWriteArrayList<>();
    private HttpServer sentry;
    private FailureReporter reporter;

    @BeforeEach
    void startFakeSentry() throws IOException {
        sentry = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        sentry.createContext("/", exchange -> {
            var body = exchange.getRequestBody();
            boolean zipped = "gzip".equals(exchange.getRequestHeaders().getFirst("Content-Encoding"));
            received.add(new String((zipped ? new GZIPInputStream(body) : body).readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        sentry.start();
    }

    @AfterEach
    void stop() {
        if (reporter != null) reporter.destroy();
        MDC.clear();
        sentry.stop(0);
    }

    private void connect() { reporter = new FailureReporter(dsn(), "0123456789abcdef", "production", false); }

    private String dsn() { return "http://clave@localhost:" + sentry.getAddress().getPort() + "/1"; }

    /** Closing sends what is waiting, so nothing arrives after this. */
    private List<JsonNode> events() {
        reporter.destroy();
        return received.stream().flatMap(String::lines).filter(line -> line.contains("\"event_id\"") && line.contains("\"level\""))
                .map(FailureReporterTest::read).toList();
    }

    private static JsonNode read(String line) {
        try {
            return JSON.readTree(line);
        } catch (IOException invalid) {
            throw new AssertionError(line, invalid);
        }
    }

    @Test
    void saysWhereWhichVersionAndWhichRequestWithoutTheCustomersData() {
        connect();
        MDC.put(LogContext.SUPPORT_CODE, "K7QM-2XRP");
        LogContext.identify(12L, 34L);
        var driver = new SQLException("ERROR: valor repetido\n  Detail: Key (nombre, telefono)=(Juana Pérez, 11 5555-1234)", "23505");
        OWN.error("Error no controlado en {} para juana@correo.com", "/api/clientes",
                new DataIntegrityViolationException("could not execute [insert Juana Pérez]", driver));

        JsonNode event = events().getFirst();
        assertThat(received.toString()).doesNotContain("Juana", "5555", "juana@correo.com", "insert");
        assertThat(event.path("release").asText()).isEqualTo("ordenfix-api@0123456");
        assertThat(event.path("environment").asText()).isEqualTo("production");
        assertThat(event.path("level").asText()).isEqualTo("error");
        assertThat(event.path("message").path("formatted").asText()).isEqualTo("Error no controlado en /api/clientes para [email]");
        assertThat(event.path("tags").path("supportCode").asText()).isEqualTo("K7QM-2XRP");
        assertThat(event.path("tags").path("workshopId").asText()).isEqualTo("12");
        assertThat(event.path("tags").path("userId").asText()).isEqualTo("34");
        assertThat(event.path("user").path("id").asText()).isEqualTo("taller-12");
        assertThat(event.path("user").has("ip_address")).isFalse();
        assertThat(event.has("server_name")).isFalse();
        assertThat(event.has("request")).isFalse();

        JsonNode exceptions = event.path("exception").path("values");
        assertThat(exceptions).hasSize(2);
        assertThat(exceptions.get(0).path("type").asText()).isEqualTo("SQLException");
        assertThat(exceptions.get(0).path("value").asText()).isEqualTo("[23505]");
        assertThat(exceptions.get(1).path("type").asText()).isEqualTo("DataIntegrityViolationException");
        JsonNode frames = exceptions.get(1).path("stacktrace").path("frames");
        JsonNode own = null;
        for (JsonNode frame : frames) if (frame.path("in_app").asBoolean()) own = frame;
        assertThat(own).isNotNull();
        assertThat(own.path("function").asText()).isEqualTo("saysWhereWhichVersionAndWhichRequestWithoutTheCustomersData");
        assertThat(own.path("lineno").asInt()).isPositive();
        // Sentry reads the last frame as the place of the failure.
        assertThat(frames.get(frames.size() - 1)).isEqualTo(own);
    }

    @Test
    void keepsTheMessageThatOnlyDescribesTheCode() {
        connect();
        OWN.error("Error no controlado en /api/ventas", new ArithmeticException("/ by zero"));
        assertThat(events().getFirst().path("exception").path("values").get(0).path("value").asText()).isEqualTo("/ by zero");
    }

    @Test
    void reportsOnlyWhatNeedsAttention() {
        connect();
        OWN.warn("Se reintenta", new IllegalStateException());
        OWN.info("Normal");
        LIBRARY.error("ERROR: duplicate key value violates unique constraint");
        LIBRARY.error("HikariPool se quedó sin conexiones", new IllegalStateException());
        OWN.error("Evento MP {} agotó sus intentos", 987654321);
        assertThat(events()).extracting(event -> event.path("message").path("formatted").asText())
                .containsExactlyInAnyOrder("HikariPool se quedó sin conexiones", "Evento MP 987654321 agotó sus intentos");
    }

    @Test
    void theSameProblemIsOneGroupWhateverTheIdentifiersSay() {
        connect();
        OWN.error("Evento MP {} agotó sus intentos (status={}, causa: {})", "2c93808472", 500, "PagoException en X.y:10");
        OWN.error("Evento MP {} agotó sus intentos (status={}, causa: {})", "77", 500, "PagoException en X.y:12");
        OWN.error("Evento MP {} agotó sus intentos (status={}, causa: {})", "78", 401, "PagoException en X.y:12");
        var groups = events().stream().map(event -> event.path("fingerprint").toString()).toList();
        assertThat(groups).hasSize(3).doesNotContain("");
        assertThat(groups.stream().distinct()).hasSize(2);
    }

    @Test
    void aFallenDatabaseDoesNotUseUpTheMonth() {
        connect();
        for (int attempt = 0; attempt < 200; attempt++) OWN.error("Error no controlado en /api/ventas", new IllegalStateException());
        assertThat(events()).hasSize(ReportBudget.PER_FAILURE);
    }

    @Test
    void withoutAnAddressNothingStarts() {
        reporter = new FailureReporter(" ", "", "local", true);
        assertThat(Sentry.isEnabled()).isFalse();
        OWN.error("Error no controlado", new IllegalStateException());
        reporter.sendTestFailure();
        assertThat(received).isEmpty();
    }

    @Test
    void aWrongAddressDoesNotStopTheServerNorAppearInTheLog() {
        try (var log = new LogCapture(FailureReporter.class)) {
            assertThatCode(() -> reporter = new FailureReporter("esto-no-es-una-direccion", "", "production", false))
                    .doesNotThrowAnyException();
            assertThat(log.only().getFormattedMessage()).contains("SENTRY_DSN").doesNotContain("esto-no-es");
        }
        assertThat(Sentry.isEnabled()).isFalse();
    }

    @Test
    void sendsATestFailureOnlyWhenAsked() {
        connect();
        reporter.sendTestFailure();
        assertThat(events()).isEmpty();

        reporter = new FailureReporter(dsn(), "", "production", true);
        reporter.sendTestFailure();
        assertThat(events()).singleElement()
                .satisfies(event -> assertThat(event.path("message").path("formatted").asText()).startsWith("Prueba de Sentry"));
    }
}
