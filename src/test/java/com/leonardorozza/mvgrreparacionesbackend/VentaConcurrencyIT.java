package com.leonardorozza.mvgrreparacionesbackend;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.BeforeEach;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Two people selling at once, on the real database and its real constraints. */
@Testcontainers
class VentaConcurrencyIT extends IntegrationTestBase {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE);

    @Autowired private JdbcTemplate jdbc;

    private String token;
    private long article;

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

    @BeforeEach
    void workshopWithFiveCables() throws Exception {
        String u = UUID.randomUUID().toString();
        token = registrar("Taller " + u, "venta-" + u + "@test.com");
        activarPro(token);
        article = idOf(authPost("/api/inventario", token, json(Map.of("nombre", "Cable", "precio", 1000, "costo", 400, "stock", 5)))
                .andExpect(status().isCreated()));
    }

    private record Result(int status, String body) { }

    private Result sell(UUID operation, int quantity) throws Exception {
        var response = authPost("/api/ventas", token, json(Map.of("operacionId", operation, "metodo", "EFECTIVO",
                "items", List.of(Map.of("articuloId", article, "cantidad", quantity, "precio", 1000))))).andReturn().getResponse();
        return new Result(response.getStatus(), response.getContentAsString());
    }

    private List<Result> together(List<Callable<Result>> actions) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(actions.size())) {
            List<Future<Result>> running = new ArrayList<>();
            for (var action : actions) {
                running.add(executor.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return action.call();
                }));
            }
            start.countDown();
            List<Result> results = new ArrayList<>();
            for (var future : running) results.add(future.get(30, TimeUnit.SECONDS));
            return results;
        }
    }

    private int stock() {
        return jdbc.queryForObject("SELECT stock FROM articulos WHERE id=?", Integer.class, article);
    }

    @Test
    void theLastUnitsAreSoldOnce() throws Exception {
        var results = together(List.of(() -> sell(UUID.randomUUID(), 3), () -> sell(UUID.randomUUID(), 3)));

        assertThat(results).extracting(Result::status).containsExactlyInAnyOrder(201, 400);
        assertThat(stock()).isEqualTo(2);
    }

    @Test
    void theSameTicketSentThreeTimesAtOnceSellsOnce() throws Exception {
        UUID operation = UUID.randomUUID();
        var results = together(List.of(() -> sell(operation, 1), () -> sell(operation, 1), () -> sell(operation, 1)));

        assertThat(results).extracting(Result::status).containsOnly(201);
        List<Long> ids = new ArrayList<>();
        for (Result result : results) ids.add(om.readTree(result.body()).get("id").asLong());
        assertThat(ids).containsOnly(ids.getFirst());
        assertThat(stock()).isEqualTo(4);
    }

    @Test
    void salesAtTheSameTimeGetDifferentNumbers() throws Exception {
        var results = together(List.of(() -> sell(UUID.randomUUID(), 1), () -> sell(UUID.randomUUID(), 1), () -> sell(UUID.randomUUID(), 1)));

        List<Integer> numbers = new ArrayList<>();
        for (Result result : results) numbers.add(om.readTree(result.body()).get("numero").asInt());
        assertThat(numbers).containsExactlyInAnyOrder(1, 2, 3);
    }

    @Test
    void voidingTwiceAtOnceReturnsTheStockOnce() throws Exception {
        long sale = om.readTree(sell(UUID.randomUUID(), 2).body()).get("id").asLong();
        Callable<Result> annul = () -> {
            var response = authPost("/api/ventas/" + sale + "/anulacion", token, json(Map.of("motivo", "Error"))).andReturn().getResponse();
            return new Result(response.getStatus(), response.getContentAsString());
        };

        assertThat(together(List.of(annul, annul))).extracting(Result::status).containsExactlyInAnyOrder(200, 409);
        assertThat(stock()).isEqualTo(5);
        JsonNode profit = node(authGet("/api/ganancias", token).andExpect(status().isOk())).get("ventas");
        assertThat(profit.get("cantidad").asInt()).isZero();
    }
}
