package com.leonardorozza.mvgrreparacionesbackend;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
class PresupuestoConcurrencyIT extends IntegrationTestBase {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("ordenfix_budget_concurrency")
            .withUsername("ordenfix")
            .withPassword("ordenfix");

    @Autowired private DataSource dataSource;
    @Autowired private JdbcTemplate jdbc;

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

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void replacementCommittedWhileResponseWaitsMakesViewedBudgetStale(boolean clone) throws Exception {
        Fixture fixture = fixture();
        Callable<ResultActions> replacement = () -> clone
                ? authPost(fixture.budgetsUrl() + "/" + fixture.budgetId() + "/represupuestar", fixture.token())
                : authPost(fixture.budgetsUrl(), fixture.token(), budgetBody());

        Results results = queuedOnRepair(fixture, replacement, () -> publicResponse(fixture, "aprobar"));

        assertThat(results.first().status()).isEqualTo(201);
        long replacementId = om.readTree(results.first().body()).get("id").asLong();
        assertThat(replacementId).isNotEqualTo(fixture.budgetId());
        assertThat(results.second().status()).isEqualTo(409);
        assertThat(om.readTree(results.second().body()).get("code").asText())
                .isEqualTo("PRESUPUESTO_DESACTUALIZADO");
        for (long id : new long[]{fixture.budgetId(), replacementId}) {
            var budget = jdbc.queryForMap("SELECT estado, fecha_respuesta FROM presupuestos WHERE id = ?", id);
            assertThat(budget.get("estado")).isEqualTo("PENDIENTE");
            assertThat(budget.get("fecha_respuesta")).isNull();
        }
        JsonNode shown = node(mvc.perform(get("/api/seguimiento/" + fixture.code()))
                .andExpect(status().isOk())).get("presupuesto");
        assertThat(shown.get("id").asLong()).isEqualTo(replacementId);
        assertThat(jdbc.queryForObject("SELECT estado FROM reparaciones WHERE id = ?", String.class,
                fixture.repairId())).isEqualTo("PRESUPUESTADO");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void oppositeWorkshopAndPublicResponsesCannotOverwriteFirstAnswer(boolean publicFirst) throws Exception {
        Fixture fixture = fixture();
        Callable<ResultActions> publicApproval = () -> publicResponse(fixture, "aprobar");
        Callable<ResultActions> workshopRejection = () -> authPost(
                fixture.budgetsUrl() + "/" + fixture.budgetId() + "/rechazar", fixture.token());
        Results results = queuedOnRepair(fixture,
                publicFirst ? publicApproval : workshopRejection,
                publicFirst ? workshopRejection : publicApproval);

        assertThat(results.first().status()).isEqualTo(200);
        // The workshop path keeps answering 400; the public path now refuses a different answer with 409.
        assertThat(results.second().status()).isEqualTo(publicFirst ? 400 : 409);
        JsonNode refusal = om.readTree(results.second().body());
        if (publicFirst) {
            assertThat(refusal.get("message").asText()).contains("ya fue respondido");
        } else {
            assertThat(refusal.get("code").asText()).isEqualTo("PRESUPUESTO_YA_RESPONDIDO");
        }
        var persisted = jdbc.queryForMap("SELECT estado, fecha_respuesta FROM presupuestos WHERE id = ?",
                fixture.budgetId());
        assertThat(persisted.get("estado")).isEqualTo(publicFirst ? "APROBADO" : "RECHAZADO");
        assertThat(persisted.get("fecha_respuesta")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT estado FROM reparaciones WHERE id = ?", String.class,
                fixture.repairId())).isEqualTo(publicFirst ? "EN_PROCESO" : "LISTO_SIN_REPARAR");
    }

    private Results queuedOnRepair(Fixture fixture, Callable<ResultActions> first,
                                    Callable<ResultActions> second) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try (Connection gate = dataSource.getConnection()) {
            gate.setAutoCommit(false);
            try {
                int gatePid;
                try (var query = gate.prepareStatement("SELECT pg_backend_pid()"); var rows = query.executeQuery()) {
                    rows.next();
                    gatePid = rows.getInt(1);
                }
                try (PreparedStatement lock = gate.prepareStatement("SELECT id FROM reparaciones WHERE id=? FOR UPDATE")) {
                    lock.setLong(1, fixture.repairId());
                    try (var row = lock.executeQuery()) {
                        assertThat(row.next()).isTrue();
                    }
                }
                Future<Response> firstResponse = executor.submit(() -> response(first.call()));
                awaitBlockedTransactions(gatePid, 1);
                Future<Response> secondResponse = executor.submit(() -> response(second.call()));
                awaitBlockedTransactions(gatePid, 2);
                gate.commit();
                return new Results(firstResponse.get(20, TimeUnit.SECONDS), secondResponse.get(20, TimeUnit.SECONDS));
            } finally {
                gate.rollback();
            }
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(20, TimeUnit.SECONDS)).isTrue();
        }
    }

    private void awaitBlockedTransactions(int gatePid, int expected) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        // Follow the actual lock graph, including a second row-lock waiter blocked behind the first.
        try (Connection observer = dataSource.getConnection();
             PreparedStatement query = observer.prepareStatement("""
                     WITH RECURSIVE blocked(pid) AS (
                         SELECT pid FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid))
                         UNION
                         SELECT activity.pid FROM pg_stat_activity activity
                         JOIN blocked ON blocked.pid = ANY(pg_blocking_pids(activity.pid))
                     ) SELECT count(*) FROM blocked
                     """)) {
            query.setInt(1, gatePid);
            while (System.nanoTime() < deadline) {
                try (var rows = query.executeQuery()) {
                    rows.next();
                    if (rows.getInt(1) >= expected) {
                        return;
                    }
                }
                Thread.sleep(25);
            }
        }
        throw new AssertionError("Expected database lock waiters behind repair gate: " + expected);
    }

    private Fixture fixture() throws Exception {
        String unique = UUID.randomUUID().toString();
        String token = registrar("Concurrent budgets", "budget-race-" + unique + "@test.com");
        activarPro(token);
        JsonNode repair = node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", "Client", "clienteTelefono", "119301", "equipoMarca", "Motorola",
                "equipoModelo", "Edge", "descripcionProblema", "Does not turn on")))
                .andExpect(status().isCreated())).get("reparacion");
        long repairId = repair.get("id").asLong();
        String budgetsUrl = "/api/reparaciones/" + repairId + "/presupuestos";
        long budgetId = idOf(authPost(budgetsUrl, token, budgetBody()).andExpect(status().isCreated()));
        return new Fixture(token, repairId, budgetId, repair.get("codigoSeguimiento").asText(), budgetsUrl);
    }

    private String budgetBody() throws Exception {
        return json(Map.of("items", List.of(Map.of(
                "descripcion", "Repair", "cantidad", 1, "precioUnitario", 1000))));
    }

    private ResultActions publicResponse(Fixture fixture, String action) throws Exception {
        return mvc.perform(post("/api/seguimiento/" + fixture.code() + "/presupuesto/" + action)
                .contentType(APPLICATION_JSON).content(json(Map.of("presupuestoId", fixture.budgetId()))));
    }

    private Response response(ResultActions result) throws Exception {
        var response = result.andReturn().getResponse();
        return new Response(response.getStatus(), response.getContentAsString());
    }

    private record Fixture(String token, long repairId, long budgetId, String code, String budgetsUrl) { }
    private record Response(int status, String body) { }
    private record Results(Response first, Response second) { }
}
