package com.leonardorozza.mvgrreparacionesbackend;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** V49 crea los índices de las listas por taller y el planificador los usa (datos sintéticos). */
@Testcontainers
class ListasReparacionesIndexMigrationIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE);

    @Test
    void createsTheTenantFirstIndexesAndTheEstadoFilterUsesThem() {
        DataSource source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        JdbcTemplate db = new JdbcTemplate(source);

        assertThat(indexDefinition(db, "idx_reparaciones_taller_estado")).contains("(taller_id, estado, id DESC)");
        assertThat(indexDefinition(db, "idx_reparaciones_taller_id")).contains("(taller_id, id DESC)");
        assertThat(indexDefinition(db, "idx_clientes_taller_nombre")).contains("(taller_id, nombre)");

        long workshop = db.queryForObject("INSERT INTO talleres(nombre) VALUES('Synthetic') RETURNING id", Long.class);
        long customer = db.queryForObject("INSERT INTO clientes(nombre,apellido,telefono,taller_id) VALUES('C','F','p',?) RETURNING id", Long.class, workshop);
        long equipment = db.queryForObject("INSERT INTO equipos(marca,modelo,cliente_id,taller_id) VALUES('M','X',?,?) RETURNING id", Long.class, customer, workshop);
        // Many workshops, so that the workshop filter is the selective one, as in production.
        db.update("INSERT INTO talleres(nombre) SELECT 'Synthetic ' || g FROM generate_series(1, 50) g");
        db.update("""
                INSERT INTO reparaciones(descripcion_problema,estado,equipo_id,taller_id)
                SELECT 'F', CASE WHEN g % 3 = 0 THEN 'INGRESADO' ELSE 'ENTREGADO' END, ?,
                       (SELECT min(id) FROM talleres) + (g % 50)
                FROM generate_series(1, 5000) g
                """, equipment);
        db.execute("ANALYZE reparaciones");

        // Deterministic: with sequential scans disallowed, the planner must pick an index that can serve the
        // tenant + estado filter, and only the tenant-first indexes (not the old single-column ones) qualify.
        List<String> plan = db.execute((java.sql.Connection connection) -> {
            try (var statement = connection.createStatement()) {
                connection.setAutoCommit(false);
                statement.execute("SET LOCAL enable_seqscan = off");
                List<String> lines = new java.util.ArrayList<>();
                try (var rows = statement.executeQuery(
                        "EXPLAIN SELECT id FROM reparaciones WHERE taller_id = " + workshop + " AND estado = 'INGRESADO'")) {
                    while (rows.next()) lines.add(rows.getString(1));
                }
                connection.rollback();
                connection.setAutoCommit(true);
                return lines;
            }
        });
        assertThat(String.join("\n", plan)).containsAnyOf(
                "idx_reparaciones_taller_estado", "idx_reparaciones_taller_id");
    }

    private static String indexDefinition(JdbcTemplate db, String name) {
        List<String> found = db.queryForList("SELECT indexdef FROM pg_indexes WHERE indexname = ?", String.class, name);
        assertThat(found).as("index " + name).hasSize(1);
        return found.getFirst();
    }
}
