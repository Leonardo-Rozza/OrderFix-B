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

/** V54 adds the digits expression index over rows that already exist, without rejecting legacy duplicates. */
@Testcontainers
class ClientesTelefonoDigitosMigrationIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE);

    @Test
    void existingRowsAreIndexedByDigitsAndLegacyDigitDuplicatesSurvive() {
        DataSource source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").target("53").load().migrate();
        JdbcTemplate db = new JdbcTemplate(source);
        long workshop = db.queryForObject("INSERT INTO talleres(nombre) VALUES('Synthetic') RETURNING id", Long.class);
        db.update("INSERT INTO clientes(nombre,apellido,telefono,taller_id) VALUES('A','F','11 4000-2222',?)", workshop);
        db.update("INSERT INTO clientes(nombre,apellido,telefono,taller_id) VALUES('B','F','(11) 4000 2222',?)", workshop);
        db.update("INSERT INTO clientes(nombre,apellido,telefono,taller_id) VALUES('C','F','+54 9 11 5555-0000',?)", workshop);

        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();

        List<String> indexes = db.queryForList(
                "SELECT indexdef FROM pg_indexes WHERE indexname = 'idx_clientes_taller_telefono_digitos'", String.class);
        assertThat(indexes).hasSize(1);
        assertThat(indexes.getFirst()).contains("taller_id").contains("regexp_replace((telefono)::text").doesNotContain("UNIQUE");

        String lookup = "SELECT nombre FROM clientes WHERE taller_id = ? "
                + "AND regexp_replace(telefono, '[^0-9]', '', 'g') = ? ORDER BY id";
        assertThat(db.queryForList(lookup, String.class, workshop, "1140002222")).containsExactly("A", "B");
        assertThat(db.queryForList(lookup, String.class, workshop, "5491155550000")).containsExactly("C");
    }
}
