package com.leonardorozza.mvgrreparacionesbackend.service.inflacion;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.InflacionMensual;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.InflacionMensualRepository;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class InflacionSyncJobTests extends IntegrationTestBase {

    // Far in the future so no other test (or the seed) reads these rows.
    private static final LocalDate M1 = LocalDate.of(2090, 1, 1);
    private static final LocalDate M2 = LocalDate.of(2090, 2, 1);

    @Autowired private InflacionMensualRepository repository;
    @Autowired private Clock clock;
    @Autowired private Environment environment;
    @Autowired private InflacionSyncJob scheduled;

    private HttpServer server;
    private final AtomicInteger status = new AtomicInteger(200);
    private final AtomicReference<String> body = new AtomicReference<>();

    @BeforeEach
    void start() throws IOException {
        repository.deleteAllById(java.util.List.of(M1, M2));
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
        repository.deleteAllById(java.util.List.of(M1, M2));
    }

    private InflacionSyncJob job() {
        InflacionClient client = new InflacionClient(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofSeconds(2));
        return new InflacionSyncJob(client, repository, clock);
    }

    private static String answer(String m1, String m2) {
        return "{\"status\":200,\"results\":[{\"idVariable\":27,\"detalle\":["
                + "{\"fecha\":\"2090-02-28\",\"valor\":" + m2 + "},{\"fecha\":\"2090-01-31\",\"valor\":" + m1 + "}]}]}";
    }

    @Test
    void theScheduledJobIsDisabledInTests() {
        assertThat(environment.getProperty("inflacion.sync.cron")).isEqualTo("-");
    }

    @Test
    void noTransactionIsOpenWhileWaitingForTheSource() {
        // A transactional proxy would hold a database connection for the whole HTTP call, and a failed write
        // would surface at commit, outside the job's own error handling.
        assertThat(AopUtils.isAopProxy(scheduled)).isFalse();
    }

    @Test
    void aValueWithMoreDecimalsThanTheColumnIsNotRewrittenEveryDay() {
        body.set(answer("2.005", "1.5"));
        job().sincronizar();
        InflacionMensual first = repository.findById(M1).orElseThrow();
        assertThat(first.getValor()).isEqualByComparingTo("2.01");

        first.setActualizadoAt(LocalDateTime.of(2000, 1, 1, 0, 0));
        repository.save(first);
        job().sincronizar();

        assertThat(repository.findById(M1).orElseThrow().getActualizadoAt()).isEqualTo(LocalDateTime.of(2000, 1, 1, 0, 0));
    }

    @Test
    void aSuccessfulRunInsertsNewMonthsAndRevisesChangedOnes() {
        body.set(answer("2.0", "1.5"));
        job().sincronizar();
        assertThat(repository.findById(M1).orElseThrow().getValor()).isEqualByComparingTo("2.0");
        assertThat(repository.findById(M2).orElseThrow().getValor()).isEqualByComparingTo("1.5");

        body.set(answer("2.4", "1.5"));
        job().sincronizar();

        InflacionMensual revised = repository.findById(M1).orElseThrow();
        assertThat(revised.getValor()).isEqualByComparingTo("2.4");
        assertThat(repository.findById(M2).orElseThrow().getValor()).isEqualByComparingTo("1.5");
    }

    @Test
    void aFailureKeepsTheStoredValuesAndDoesNotThrow() {
        body.set(answer("2.0", "1.5"));
        job().sincronizar();

        status.set(500);
        body.set(answer("9.9", "9.9"));
        job().sincronizar();

        assertThat(repository.findById(M1).orElseThrow().getValor()).isEqualByComparingTo("2.0");

        status.set(200);
        body.set("{\"status\":200,\"results\":[{\"idVariable\":27,\"detalle\":[{\"fecha\":\"2090-01-31\",\"valor\":900}]}]}");
        job().sincronizar();

        assertThat(repository.findById(M1).orElseThrow().getValor()).isEqualByComparingTo(new BigDecimal("2.0"));
    }
}
