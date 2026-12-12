package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real committed repair APIs and Flyway; no SMTP, providers, shared database or scheduler. */
@Testcontainers
@Import(RepairReadyEmailCaptureIT.NoScheduling.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RepairReadyEmailCaptureIT extends IntegrationTestBase {
    private static final String TABLE = "reparacion_email_eventos";
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("ordenfix_ready_email_capture")
            .withUsername("ordenfix").withPassword("ordenfix")
            .withLabel("ordenfix.proof", "repair-ready-email-e1");
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactions;

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("ordenfix.reparaciones.email.enabled", () -> "true");
        registry.add("app.public-url", () -> "https://repair.synthetic.invalid");
        registry.add("mail.enabled", () -> "false");
        registry.add("mercadopago.enabled", () -> "false");
        registry.add("mercadopago.checkout-enabled", () -> "false");
        registry.add("photos.private.enabled", () -> "false");
        registry.add("exports.jobs.enabled", () -> "false");
        registry.add("ordenfix.cuenta.cierre.http-enabled", () -> "false");
        registry.add("ordenfix.cuenta.cierre.notifications-enabled", () -> "false");
        registry.add("ordenfix.recovery.quarantine", () -> "false");
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void completionCapturesOneCommittedEventAndSameStateReplayDoesNotDuplicate(boolean put) throws Exception {
        Fixture f = fixture(true);
        complete(f, put);
        assertThat(owner().queryForObject("SELECT estado FROM reparaciones WHERE id=?", String.class, f.repair()))
                .isEqualTo("COMPLETADO");
        assertThat(rows(f.repair())).singleElement().satisfies(row -> {
            assertThat(row.get("taller_id")).isEqualTo(f.workshop());
            assertThat(row.get("evento")).isEqualTo("COMPLETADO");
            assertThat(row.get("estado")).isEqualTo("PENDIENTE");
        });
        complete(f, put);
        assertThat(rows(f.repair())).hasSize(1);
        assertThat(emails.ultimoCuerpo(f.customerEmail())).isNull();
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void missingCustomerEmailStillCompletesAndRecordsTheReason(boolean put) throws Exception {
        Fixture f = fixture(false);
        complete(f, put);
        assertThat(rows(f.repair())).singleElement().satisfies(row ->
                assertThat(row.get("estado")).isEqualTo("SIN_EMAIL"));
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void completionAndEventHaveTheSamePhysicalCommitAndRollback(boolean rollback) throws Exception {
        Fixture f = fixture(true);
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            try { complete(f, false); } catch (Exception failure) { throw new AssertionError(failure); }
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + TABLE + " WHERE reparacion_id=?", Long.class, f.repair())).isEqualTo(1);
            assertThat(rows(f.repair())).isEmpty();
            assertThat(owner().queryForObject("SELECT estado FROM reparaciones WHERE id=?", String.class, f.repair())).isEqualTo("EN_PROCESO");
            if (rollback) transaction.setRollbackOnly();
        });
        if (rollback) {
            assertThat(rows(f.repair())).isEmpty();
            assertThat(owner().queryForObject("SELECT estado FROM reparaciones WHERE id=?", String.class, f.repair())).isEqualTo("EN_PROCESO");
        } else {
            assertThat(rows(f.repair())).hasSize(1);
            assertThat(owner().queryForObject("SELECT xmin::text FROM " + TABLE + " WHERE reparacion_id=?", String.class, f.repair()))
                    .isEqualTo(owner().queryForObject("SELECT xmin::text FROM reparaciones WHERE id=?", String.class, f.repair()));
        }
    }

    @Test void directCreationOtherStatesAndInvalidTransitionsDoNotEnqueue() throws Exception {
        Fixture f = fixture(true);
        assertThat(rows(f.repair())).isEmpty();
        authPatch("/api/reparaciones/" + f.repair() + "/estado", f.token(), json(Map.of("estado", "INGRESADO")))
                .andExpect(status().isConflict());
        authPatch("/api/reparaciones/" + f.repair() + "/estado", f.token(), json(Map.of("estado", "NO_REPARABLE")))
                .andExpect(status().isOk());
        assertThat(rows(f.repair())).isEmpty();
        // A new order can no longer start as COMPLETADO, so a completed-on-creation event cannot exist.
        authPost("/api/reparaciones", f.token(), json(Map.of(
                "equipoId", f.equipment(), "descripcionProblema", "Synthetic issue", "estado", "COMPLETADO")))
                .andExpect(status().isBadRequest());
        long direct = idOf(authPost("/api/reparaciones", f.token(), json(Map.of(
                "equipoId", f.equipment(), "descripcionProblema", "Synthetic issue", "estado", "EN_PROCESO")))
                .andExpect(status().isCreated()));
        assertThat(rows(direct)).isEmpty();
    }

    @Test void databaseUniquenessAndWorkshopForeignKeyCannotBeBypassed() throws Exception {
        Fixture f = fixture(true);
        Fixture foreign = fixture(true);
        authPatch("/api/reparaciones/" + f.repair() + "/estado", foreign.token(), json(Map.of("estado", "COMPLETADO")))
                .andExpect(status().isNotFound());
        assertThat(rows(f.repair())).isEmpty();
        assertThatThrownBy(() -> insert(f.repair(), foreign.workshop())).isInstanceOf(DataIntegrityViolationException.class);
        complete(f, false);
        assertThatThrownBy(() -> insert(f.repair(), f.workshop())).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(rows(f.repair())).hasSize(1);
        assertThat(rows(f.repair()).toString()).doesNotContain(f.customerEmail());
        assertThat(owner().queryForList("SELECT column_name FROM information_schema.columns WHERE table_name=?", String.class, TABLE))
                .containsExactlyInAnyOrder("id", "taller_id", "reparacion_id", "evento", "estado", "created_at",
                        "attempt_count", "available_at", "lease_token", "lease_until", "accepted_at", "updated_at");
    }

    @Test void persistenceFailureRollsBackCompletionInsteadOfLosingItsEvent() throws Exception {
        Fixture f = fixture(true);
        owner().execute("ALTER TABLE " + TABLE + " ADD CONSTRAINT synthetic_capture_failure CHECK (false) NOT VALID");
        try {
            authPatch("/api/reparaciones/" + f.repair() + "/estado", f.token(), json(Map.of("estado", "COMPLETADO")))
                    .andExpect(status().isConflict());
            assertThat(rows(f.repair())).isEmpty();
            assertThat(owner().queryForObject("SELECT estado FROM reparaciones WHERE id=?", String.class, f.repair())).isEqualTo("EN_PROCESO");
        } finally {
            owner().execute("ALTER TABLE " + TABLE + " DROP CONSTRAINT synthetic_capture_failure");
        }
    }

    @Test void concurrentPutAndPatchWaitForTheSameRepairLockAndCaptureOnce() throws Exception {
        Fixture f = fixture(true);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var futures = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
                jdbc.queryForList("SELECT id FROM reparaciones WHERE id=? FOR UPDATE", f.repair());
                for (boolean put : new boolean[]{false, true}) futures.add(pool.submit(() -> {
                    try { complete(f, put); } catch (Exception failure) { throw new AssertionError(failure); }
                }));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (System.nanoTime() < deadline && waitingRepairLocks() < 2) {
                    try { Thread.sleep(20); } catch (InterruptedException failure) { Thread.currentThread().interrupt(); throw new AssertionError(failure); }
                }
                assertThat(waitingRepairLocks()).as("PUT and PATCH blocked on the owned repair lock").isEqualTo(2);
                assertThat(futures).allMatch(future -> !future.isDone());
            });
            for (var future : futures) future.get(10, TimeUnit.SECONDS);
        }
        assertThat(rows(f.repair())).hasSize(1);
        assertThat(owner().queryForObject("SELECT estado FROM reparaciones WHERE id=?", String.class, f.repair())).isEqualTo("COMPLETADO");
    }

    private int waitingRepairLocks() {
        return owner().queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND wait_event_type='Lock' AND lower(query) LIKE 'select%reparaciones%for%update%'", Integer.class);
    }

    private void insert(long repair, long workshop) {
        owner().update("INSERT INTO " + TABLE + " VALUES (?, ?, ?, 'COMPLETADO', 'PENDIENTE', CURRENT_TIMESTAMP)", UUID.randomUUID(), workshop, repair);
    }

    private Fixture fixture(boolean email) throws Exception {
        String identity = UUID.randomUUID().toString();
        String token = registrar("Ready " + identity, identity + "@owner.synthetic.invalid");
        JsonNode created = node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", "Customer", "clienteTelefono", "1100000000",
                "equipoMarca", "Synthetic", "equipoModelo", "Model", "descripcionProblema", "Synthetic issue")))
                .andExpect(status().isCreated()));
        long repair = created.get("reparacion").get("id").asLong();
        long equipment = created.get("equipoId").asLong();
        String customerEmail = identity + "@customer.synthetic.invalid";
        if (email) jdbc.update("UPDATE clientes SET email=? WHERE id=?", customerEmail, created.get("clienteId").asLong());
        authPatch("/api/reparaciones/" + repair + "/estado", token, json(Map.of("estado", "EN_PROCESO")))
                .andExpect(status().isOk());
        long workshop = owner().queryForObject("SELECT taller_id FROM reparaciones WHERE id=?", Long.class, repair);
        return new Fixture(token, repair, equipment, workshop, customerEmail);
    }

    private void complete(Fixture f, boolean put) throws Exception {
        if (put) authPut("/api/reparaciones/" + f.repair(), f.token(), json(Map.of(
                "equipoId", f.equipment(), "descripcionProblema", "Synthetic issue", "estado", "COMPLETADO")))
                .andExpect(status().isOk());
        else authPatch("/api/reparaciones/" + f.repair() + "/estado", f.token(), json(Map.of("estado", "COMPLETADO")))
                .andExpect(status().isOk());
    }

    private List<Map<String, Object>> rows(long repair) {
        JdbcTemplate committed = owner();
        // Baseline has no event table: the RED assertion is missing behavior, not a SQL/classpath error.
        if (committed.queryForObject("SELECT to_regclass('public." + TABLE + "')::text", String.class) == null) return List.of();
        return committed.queryForList("SELECT * FROM " + TABLE + " WHERE reparacion_id=?", repair);
    }

    private JdbcTemplate owner() {
        return new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
    }

    private record Fixture(String token, long repair, long equipment, long workshop, String customerEmail) {}

    @TestConfiguration(proxyBeanMethods = false)
    static class NoScheduling {
        @Bean static BeanFactoryPostProcessor disableSchedulers() {
            return factory -> {
                String name = "org.springframework.context.annotation.internalScheduledAnnotationProcessor";
                if (factory.containsBeanDefinition(name)) ((BeanDefinitionRegistry) factory).removeBeanDefinition(name);
            };
        }
    }
}
