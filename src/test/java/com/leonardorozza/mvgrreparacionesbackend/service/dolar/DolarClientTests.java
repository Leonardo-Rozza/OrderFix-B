package com.leonardorozza.mvgrreparacionesbackend.service.dolar;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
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
class DolarClientTests {

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    private DolarClient serving(int status, String body) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return new DolarClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofSeconds(2));
    }

    private static String body(int idVariable, String detalle) {
        return "{\"status\":200,\"results\":[{\"idVariable\":" + idVariable + ",\"detalle\":[" + detalle + "]}]}";
    }

    @Test
    void aGoodAnswerIsMappedByPublishedDay() throws Exception {
        DolarClient client = serving(200, body(4,
                "{\"fecha\":\"2026-12-18\",\"valor\":1649.18000000000},{\"fecha\":\"2026-12-17\",\"valor\":1644.69}"));

        Map<LocalDate, BigDecimal> values = client.fetch();

        assertThat(values).hasSize(2);
        assertThat(values.get(LocalDate.of(2026, 12, 18))).isEqualByComparingTo("1649.18");
        assertThat(values.get(LocalDate.of(2026, 12, 17))).isEqualByComparingTo("1644.69");
    }

    @Test
    void aWrongVariableIsRejectedWhole() throws Exception {
        DolarClient client = serving(200, body(27, "{\"fecha\":\"2026-12-18\",\"valor\":1649.18}"));

        assertThatThrownBy(client::fetch).isInstanceOf(DolarUnavailableException.class);
    }

    @Test
    void valuesOutsideTheSaneRangeRejectTheWholeResponse() throws Exception {
        for (String valor : new String[] {"0", "-5", "0.5", "10000", "99999999"}) {
            DolarClient client = serving(200, body(4,
                    "{\"fecha\":\"2026-12-18\",\"valor\":1649.18},{\"fecha\":\"2026-12-17\",\"valor\":" + valor + "}"));
            assertThatThrownBy(client::fetch).as(valor).isInstanceOf(DolarUnavailableException.class);
            server.stop(0);
        }
    }

    @Test
    void aWrongShapeOrStatusIsRejectedWithoutTheBody() throws Exception {
        DolarClient client = serving(200, "secret-body-marker");
        assertThatThrownBy(client::fetch).isInstanceOf(DolarUnavailableException.class)
                .hasMessageNotContaining("secret-body-marker");
        server.stop(0);

        DolarClient failing = serving(500, body(4, "{\"fecha\":\"2026-12-18\",\"valor\":1649.18}"));
        assertThatThrownBy(failing::fetch).isInstanceOf(DolarUnavailableException.class);
    }

    @Test
    void anOversizedResponseIsRejected() throws Exception {
        String padding = " ".repeat(DolarClient.MAX_RESPONSE_BYTES + 1);
        DolarClient client = serving(200, body(4, "{\"fecha\":\"2026-12-18\",\"valor\":1649.18}") + padding);

        assertThatThrownBy(client::fetch).isInstanceOf(DolarUnavailableException.class);
    }
}
