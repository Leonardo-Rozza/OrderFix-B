package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Editing the workshop while an order is being created must not take the order counter back: it would repeat a number. */
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class TallerDatosConcurrencyIT extends IntegrationTestBase {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("taller_datos")
            .withUsername("synthetic_owner").withPassword("synthetic_password");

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
    @CsvSource({"nombre, Taller Renombrado", "telefono, 1155559999"})
    void anEditWaitsForTheOrderInProgressAndKeepsItsNumber(String campo, String valor) throws Exception {
        String email = "contador-" + campo + "@test.com";
        String admin = registrar("Taller Contador", email);
        Long tallerId = jdbc.queryForObject("SELECT taller_id FROM users WHERE email = ?", Long.class, email);

        try (var executor = Executors.newSingleThreadExecutor(); var orden = dataSource.getConnection()) {
            orden.setAutoCommit(false);
            try (var update = orden.prepareStatement(
                    "UPDATE talleres SET secuencia_orden = 41, anio_secuencia_orden = 2026 WHERE id = ?")) {
                update.setLong(1, tallerId);
                assertThat(update.executeUpdate()).isOne();
            }

            var edicion = executor.submit(() -> authPatch("/api/taller/" + campo, admin, json(Map.of(campo, valor)))
                    .andReturn().getResponse().getStatus());
            esperarBloqueo();
            orden.commit();

            assertThat(edicion.get(20, TimeUnit.SECONDS)).isEqualTo(200);
        }

        var fila = jdbc.queryForMap("SELECT " + campo + " AS valor, secuencia_orden FROM talleres WHERE id = ?", tallerId);
        assertThat(fila).containsEntry("valor", valor).containsEntry("secuencia_orden", 41);
    }

    private void esperarBloqueo() throws InterruptedException {
        Instant limite = Instant.now().plus(Duration.ofSeconds(15));
        while (Instant.now().isBefore(limite)) {
            Integer esperando = jdbc.queryForObject("""
                    SELECT count(*) FROM pg_stat_activity
                     WHERE datname = current_database() AND wait_event_type = 'Lock' AND query ILIKE '%talleres%'
                    """, Integer.class);
            if (esperando != null && esperando > 0) return;
            Thread.sleep(50);
        }
        throw new AssertionError("The edit never waited for the order in progress.");
    }
}
