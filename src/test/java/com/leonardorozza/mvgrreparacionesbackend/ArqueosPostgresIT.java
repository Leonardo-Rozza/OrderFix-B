package com.leonardorozza.mvgrreparacionesbackend;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.flows.ArqueosTests;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.ThrowingSupplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Every rule of the cash closing again on the real database, plus the ones that need movements at the same time. */
@Testcontainers
class ArqueosPostgresIT extends ArqueosTests {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE);

    private static final AtomicInteger PHONES = new AtomicInteger();

    @Autowired private JdbcTemplate db;
    @Autowired private PlatformTransactionManager transactions;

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

    private long repair(String token) throws Exception {
        long client = idOf(authPost("/api/clientes", token, json(Map.of("nombre", "Ana", "apellido", "Paz", "telefono", "11" + (10_000_000 + PHONES.incrementAndGet())))));
        long device = idOf(authPost("/api/equipos", token, json(Map.of("tipo", "CELULAR", "marca", "Samsung", "modelo", "A32", "clienteId", client))));
        long repair = idOf(authPost("/api/reparaciones", token, json(Map.of("descripcionProblema", "Pantalla", "equipoId", device))));
        fijarPrecioFinal(token, repair, 1_000_000);
        return repair;
    }

    private int charge(String token, long repair, int amount) throws Exception {
        return authPost("/api/reparaciones/" + repair + "/cobros", token,
                json(Map.of("operacionId", UUID.randomUUID(), "monto", amount, "metodo", "EFECTIVO"))).andReturn().getResponse().getStatus();
    }

    @Test
    void everyMovementFallsInExactlyOnePeriodEvenWhenTheyComeAtOnce() throws Exception {
        String token = taller();
        List<Long> repairs = List.of(repair(token), repair(token), repair(token));
        long earlier = venta(token, 5000, "EFECTIVO");
        empezar(token, 0);

        List<Callable<Integer>> actions = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            int amount = 1 << (i % 10);
            long repair = repairs.get(i % 3);
            actions.add(() -> charge(token, repair, amount));
            if (i % 3 == 0) {
                actions.add(() -> { salida(token, amount, "ENVIOS", "EFECTIVO", null); return 201; });
                // Nothing is left in the drawer, so each closing is exactly the movements of its period.
                actions.add(() -> cerrar(token, Map.of("operacionId", UUID.randomUUID(), "contado", 0)).andReturn().getResponse().getStatus());
            }
        }
        actions.add(() -> { anularVenta(token, earlier); return 201; });
        assertThat(together(actions)).containsOnly(201);
        cierre(token, 0);

        long workshop = tallerIdFromToken(token);
        assertThat(sum("SELECT sum(cobros) FROM arqueos WHERE taller_id=?", workshop))
                .isEqualByComparingTo(sum("SELECT sum(monto) FROM cobros WHERE anulado_at IS NULL AND taller_id=?", workshop));
        assertThat(sum("SELECT sum(salidas) FROM arqueos WHERE taller_id=?", workshop))
                .isEqualByComparingTo(sum("SELECT sum(monto) FROM salidas WHERE taller_id=?", workshop));
        assertThat(sum("SELECT sum(anulaciones) FROM arqueos WHERE taller_id=?", workshop)).isEqualByComparingTo("-5000");
        // Each period starts exactly where the previous one ended.
        assertThat(db.queryForObject("""
                SELECT count(*) FROM (SELECT desde, lag(hasta) OVER (ORDER BY hasta, id) AS previous FROM arqueos WHERE taller_id=?) p
                WHERE desde IS DISTINCT FROM previous
                """, Long.class, workshop)).isZero();
    }

    /**
     * While a closing holds the workshop, whoever moves cash waits and only then reads the clock. Reading it before would
     * leave the movement out of that closing, which did not see it, and out of the next one, which starts later.
     */
    @Test
    void aMovementThatWaitsForAClosingIsLaterThanTheClosing() throws Exception {
        String token = taller();
        long repair = repair(token);
        charge(token, repair, 10);
        long charge = db.queryForObject("SELECT id FROM cobros WHERE reparacion_id=?", Long.class, repair);
        long sale = venta(token, 20, "EFECTIVO");
        long expense = salida(token, 30, "ENVIOS", "EFECTIVO", null);

        assertLaterThanTheClosing(token, () -> { charge(token, repair, 40); return "SELECT created_at FROM cobros WHERE monto=40 AND reparacion_id=" + repair; });
        assertLaterThanTheClosing(token, () -> {
            authPost("/api/reparaciones/" + repair + "/cobros/" + charge + "/anulacion", token, json(Map.of("motivo", "Error")));
            return "SELECT anulado_at FROM cobros WHERE id=" + charge;
        });
        assertLaterThanTheClosing(token, () -> { anularVenta(token, sale); return "SELECT anulado_at FROM cobros WHERE venta_id=" + sale; });
        assertLaterThanTheClosing(token, () -> {
            authPost("/api/salidas/" + expense + "/anulacion", token, json(Map.of("motivo", "Error")));
            return "SELECT anulada_at FROM salidas WHERE id=" + expense;
        });
        assertLaterThanTheClosing(token, () -> "SELECT created_at FROM ventas WHERE id=" + venta(token, 50, "EFECTIVO"));
        assertLaterThanTheClosing(token, () -> "SELECT created_at FROM salidas WHERE id=" + salida(token, 60, "ENVIOS", "EFECTIVO", null));
    }

    private void assertLaterThanTheClosing(String token, ThrowingSupplier<String> movement) throws Exception {
        long workshop = tallerIdFromToken(token);
        CountDownLatch held = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<LocalDateTime> closing = executor.submit(() -> new TransactionTemplate(transactions).execute(status -> {
                db.queryForList("SELECT id FROM talleres WHERE id=? FOR NO KEY UPDATE", workshop);
                held.countDown();
                db.queryForList("SELECT pg_sleep(0.7)");
                return LocalDateTime.now();
            }));
            assertThat(held.await(10, TimeUnit.SECONDS)).isTrue();
            Future<String> written = executor.submit(() -> {
                try {
                    return movement.get();
                } catch (Throwable failure) {
                    throw new IllegalStateException(failure);
                }
            });
            String moment = written.get(30, TimeUnit.SECONDS);
            assertThat(db.queryForObject(moment, LocalDateTime.class)).as(moment).isAfterOrEqualTo(closing.get(30, TimeUnit.SECONDS));
        }
    }

    @Test
    void theSameClosingSentThreeTimesAtOnceIsOne() throws Exception {
        String token = taller();
        empezar(token, 100);
        Map<String, Object> body = cuenta(100);
        Callable<Integer> send = () -> cerrar(token, body).andReturn().getResponse().getStatus();
        assertThat(together(List.of(send, send, send))).containsOnly(201);
        JsonNode history = node(authGet("/api/arqueos", token)).get("content");
        assertThat(history).hasSize(2);
        long id = history.get(0).get("id").asLong();
        Callable<Integer> annul = () -> authPost("/api/arqueos/" + id + "/anulacion", token, json(Map.of("motivo", "Error")))
                .andReturn().getResponse().getStatus();
        assertThat(together(List.of(annul, annul))).containsExactlyInAnyOrder(200, 409);
    }

    private BigDecimal sum(String sql, long workshop) {
        return db.queryForObject(sql, BigDecimal.class, workshop);
    }

    private static List<Integer> together(List<Callable<Integer>> actions) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(8)) {
            List<Future<Integer>> running = new ArrayList<>();
            for (var action : actions) {
                running.add(executor.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return action.call();
                }));
            }
            start.countDown();
            List<Integer> results = new ArrayList<>();
            for (var future : running) results.add(future.get(60, TimeUnit.SECONDS));
            return results;
        }
    }
}
