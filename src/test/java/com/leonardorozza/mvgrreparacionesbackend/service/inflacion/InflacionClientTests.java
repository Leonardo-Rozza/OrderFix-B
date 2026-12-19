package com.leonardorozza.mvgrreparacionesbackend.service.inflacion;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The client is exercised against a loopback server: tests never reach the real central bank. */
class InflacionClientTests {

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    private InflacionClient serving(int status, String body, Duration pause) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            try {
                if (pause != null) Thread.sleep(pause.toMillis());
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            } catch (InterruptedException | IOException ignored) {
                // the client gave up
            } finally {
                exchange.close();
            }
        });
        server.start();
        URI origin = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        return new InflacionClient(origin, Duration.ofSeconds(2));
    }

    private static String body(int idVariable, String detalle) {
        return "{\"status\":200,\"results\":[{\"idVariable\":" + idVariable + ",\"detalle\":[" + detalle + "]}]}";
    }

    @Test
    void aGoodAnswerIsMappedToTheFirstDayOfEachMonth() throws Exception {
        InflacionClient client = serving(200, body(27,
                "{\"fecha\":\"2026-11-30\",\"valor\":1.50000000000},{\"fecha\":\"2026-10-31\",\"valor\":2.2}"), null);

        Map<LocalDate, java.math.BigDecimal> values = client.fetch();

        assertThat(values).hasSize(2);
        assertThat(values.get(LocalDate.of(2026, 11, 1))).isEqualByComparingTo("1.5");
        assertThat(values.get(LocalDate.of(2026, 10, 1))).isEqualByComparingTo("2.2");
    }

    @Test
    void aWrongVariableIsRejectedWhole() throws Exception {
        InflacionClient client = serving(200, body(5, "{\"fecha\":\"2026-11-30\",\"valor\":1.5}"), null);

        assertThatThrownBy(client::fetch).isInstanceOf(InflacionUnavailableException.class);
    }

    @Test
    void aWrongShapeIsRejectedWhole() throws Exception {
        for (String bad : new String[] {
                "{}", "[]", "not json", "{\"results\":[]}",
                "{\"results\":[{\"idVariable\":27}]}",
                "{\"results\":[{\"idVariable\":27,\"detalle\":[]}]}",
                body(27, "{\"fecha\":\"2026-11-30\"}"),
                body(27, "{\"fecha\":\"nope\",\"valor\":1.5}"),
                body(27, "{\"fecha\":\"2026-11-30\",\"valor\":\"1.5\"}")}) {
            InflacionClient client = serving(200, bad, null);
            assertThatThrownBy(client::fetch).as(bad).isInstanceOf(InflacionUnavailableException.class);
            server.stop(0);
        }
    }

    @Test
    void oneValueOutOfRangeRejectsTheWholeResponse() throws Exception {
        InflacionClient client = serving(200, body(27,
                "{\"fecha\":\"2026-11-30\",\"valor\":1.5},{\"fecha\":\"2026-10-31\",\"valor\":150}"), null);

        assertThatThrownBy(client::fetch).isInstanceOf(InflacionUnavailableException.class);
    }

    @Test
    void anOversizedResponseIsRejected() throws Exception {
        String padding = " ".repeat(InflacionClient.MAX_RESPONSE_BYTES + 1);
        InflacionClient client = serving(200, body(27, "{\"fecha\":\"2026-11-30\",\"valor\":1.5}") + padding, null);

        assertThatThrownBy(client::fetch).isInstanceOf(InflacionUnavailableException.class);
    }

    @Test
    void aNon200AnswerIsRejected() throws Exception {
        InflacionClient client = serving(500, body(27, "{\"fecha\":\"2026-11-30\",\"valor\":1.5}"), null);

        assertThatThrownBy(client::fetch).isInstanceOf(InflacionUnavailableException.class);
    }

    @Test
    void aSlowServerTimesOut() throws Exception {
        InflacionClient client = serving(200, body(27, "{\"fecha\":\"2026-11-30\",\"valor\":1.5}"),
                Duration.ofSeconds(5));
        InflacionClient fast = new InflacionClient(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofMillis(300));

        assertThatThrownBy(fast::fetch).isInstanceOf(InflacionUnavailableException.class);
    }

    @Test
    void failuresNeverCarryTheResponseBody() throws Exception {
        InflacionClient client = serving(200, "secret-body-marker", null);

        assertThatThrownBy(client::fetch).hasMessageNotContaining("secret-body-marker");
    }
}
