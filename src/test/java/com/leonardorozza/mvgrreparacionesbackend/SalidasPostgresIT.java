package com.leonardorozza.mvgrreparacionesbackend;

import com.leonardorozza.mvgrreparacionesbackend.flows.SalidasTests;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Every rule of the expenses again on the real database, plus the ones that need two requests at once. */
@Testcontainers
class SalidasPostgresIT extends SalidasTests {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE);

    @Autowired private JdbcTemplate db;

    @DynamicPropertySource
    static void configurePostgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.PostgreSQLDialect");
    }

    @Test
    void theSameFormSentThreeTimesAtOnceRegistersOnce() throws Exception {
        String token = workshop();
        String body = json(Map.of("operacionId", UUID.randomUUID(), "monto", 100, "metodo", "EFECTIVO", "categoria", "ENVIOS"));
        Callable<Integer> send = () -> authPost("/api/salidas", token, body).andReturn().getResponse().getStatus();

        assertThat(together(List.of(send, send, send))).containsOnly(201);
        assertThat(db.queryForObject("SELECT count(*) FROM salidas WHERE taller_id=?", Long.class, tallerIdFromToken(token))).isEqualTo(1);
    }

    @Test
    void voidingTwiceAtOnceVoidsOnce() throws Exception {
        String token = workshop();
        long id = idOf(authPost("/api/salidas", token, json(Map.of("operacionId", UUID.randomUUID(), "monto", 100,
                "metodo", "EFECTIVO", "categoria", "ENVIOS"))));
        Callable<Integer> annul = () -> authPost("/api/salidas/" + id + "/anulacion", token, json(Map.of("motivo", "Error")))
                .andReturn().getResponse().getStatus();

        assertThat(together(List.of(annul, annul))).containsExactlyInAnyOrder(200, 409);
    }

    private String workshop() throws Exception {
        String u = UUID.randomUUID().toString();
        String token = registrar("Taller " + u, "salida-" + u + "@test.com");
        activarPro(token);
        return token;
    }

    private static List<Integer> together(List<Callable<Integer>> actions) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(actions.size())) {
            List<Future<Integer>> running = new ArrayList<>();
            for (var action : actions) {
                running.add(executor.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return action.call();
                }));
            }
            start.countDown();
            List<Integer> results = new ArrayList<>();
            for (var future : running) results.add(future.get(30, TimeUnit.SECONDS));
            return results;
        }
    }
}
