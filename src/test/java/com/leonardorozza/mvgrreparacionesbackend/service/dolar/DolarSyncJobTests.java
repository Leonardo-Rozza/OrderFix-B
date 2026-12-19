package com.leonardorozza.mvgrreparacionesbackend.service.dolar;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.CotizacionDolar;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.CotizacionDolarRepository;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class DolarSyncJobTests extends IntegrationTestBase {

    // Far in the future so no other test (or the seed) reads these rows.
    private static final LocalDate D1 = LocalDate.of(2090, 1, 1);
    private static final LocalDate D2 = LocalDate.of(2090, 1, 2);

    @Autowired private CotizacionDolarRepository repository;
    @Autowired private Clock clock;
    @Autowired private Environment environment;
    @Autowired private DolarSyncJob scheduled;

    private HttpServer server;
    private final AtomicInteger status = new AtomicInteger(200);
    private final AtomicReference<String> body = new AtomicReference<>();

    @BeforeEach
    void start() throws IOException {
        repository.deleteAllById(List.of(D1, D2));
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            byte[] bytes = body.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status.get(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
        repository.deleteAllById(List.of(D1, D2));
    }

    private DolarSyncJob job() {
        DolarClient client = new DolarClient(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofSeconds(2));
        return new DolarSyncJob(client, repository, clock);
    }

    private static String answer(String d1, String d2) {
        return "{\"status\":200,\"results\":[{\"idVariable\":4,\"detalle\":["
                + "{\"fecha\":\"2090-01-02\",\"valor\":" + d2 + "},{\"fecha\":\"2090-01-01\",\"valor\":" + d1 + "}]}]}";
    }

    @Test
    void theScheduledJobIsDisabledInTests() {
        assertThat(environment.getProperty("dolar.sync.cron")).isEqualTo("-");
    }

    @Test
    void noTransactionIsOpenWhileWaitingForTheSource() {
        assertThat(AopUtils.isAopProxy(scheduled)).isFalse();
    }

    @Test
    void aValueWithMoreDecimalsThanTheColumnIsNotRewrittenEveryDay() {
        body.set(answer("1650.005", "1651"));
        job().sincronizar();
        CotizacionDolar first = repository.findById(D1).orElseThrow();
        assertThat(first.getValor()).isEqualByComparingTo("1650.01");

        first.setActualizadoAt(LocalDateTime.of(2000, 1, 1, 0, 0));
        repository.save(first);
        job().sincronizar();

        assertThat(repository.findById(D1).orElseThrow().getActualizadoAt())
                .isEqualTo(LocalDateTime.of(2000, 1, 1, 0, 0));
    }

    @Test
    void aSuccessfulRunInsertsNewDaysAndRevisesChangedOnes() {
        body.set(answer("1650", "1651"));
        job().sincronizar();
        assertThat(repository.findById(D1).orElseThrow().getValor()).isEqualByComparingTo("1650");
        assertThat(repository.findById(D2).orElseThrow().getValor()).isEqualByComparingTo("1651");

        body.set(answer("1655", "1651"));
        job().sincronizar();

        assertThat(repository.findById(D1).orElseThrow().getValor()).isEqualByComparingTo("1655");
        assertThat(repository.findById(D2).orElseThrow().getValor()).isEqualByComparingTo("1651");
    }

    @Test
    void aFailureKeepsTheStoredValuesAndDoesNotThrow() {
        body.set(answer("1650", "1651"));
        job().sincronizar();

        status.set(500);
        body.set(answer("9", "9"));
        job().sincronizar();
        assertThat(repository.findById(D1).orElseThrow().getValor()).isEqualByComparingTo("1650");

        status.set(200);
        body.set("{\"status\":200,\"results\":[{\"idVariable\":4,\"detalle\":[{\"fecha\":\"2090-01-01\",\"valor\":90000}]}]}");
        job().sincronizar();

        assertThat(repository.findById(D1).orElseThrow().getValor()).isEqualByComparingTo("1650");
    }
}
