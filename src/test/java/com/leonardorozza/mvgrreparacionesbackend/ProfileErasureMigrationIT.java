package com.leonardorozza.mvgrreparacionesbackend;

import org.flywaydb.core.Flyway;
import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

/** Exercises the same V37-to-V38 upgrade as an existing deployment, with synthetic data only. */
@Testcontainers
class ProfileErasureMigrationIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withCreateContainerCmdModifier(command -> command.getHostConfig().withPortBindings(
                    new PortBinding(Ports.Binding.bindIp("127.0.0.1"), ExposedPort.tcp(5432))));

    @Test
    void upgradesV37AndAccreditsV38WithoutPendingMigrations() {
        var source = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration")
                .target("37").load().migrate();
        var flyway = Flyway.configure().dataSource(source).locations("classpath:db/migration").target("38").load();

        assertThat(flyway.migrate().migrationsExecuted).isOne();
        flyway.validate();
        assertThat(flyway.info().current().getVersion().toString()).isEqualTo("38");
        assertThat(flyway.info().pending()).isEmpty();
        assertV38Applied(new JdbcTemplate(source));
        assertThat(flyway.migrate().migrationsExecuted).isZero();

        // Separate databases allocate different row-type OIDs; both must accredit identically.
        new JdbcTemplate(source).execute("CREATE DATABASE v38_clean");
        var clean = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/v38_clean"),
                POSTGRES.getUsername(), POSTGRES.getPassword());
        var cleanFlyway = Flyway.configure().dataSource(clean).locations("classpath:db/migration").target("38").load();
        assertThat(cleanFlyway.migrate().migrationsExecuted).isEqualTo(38);
        cleanFlyway.validate();
        assertThat(cleanFlyway.info().pending()).isEmpty();
        assertV38Applied(new JdbcTemplate(clean));
    }

    /** Flyway history plus the V38 function being present is the schema accreditation for this migration. */
    private static void assertV38Applied(JdbcTemplate jdbc) {
        assertThat(jdbc.queryForObject(
                "SELECT success FROM flyway_schema_history WHERE version = '38'", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace "
                        + "WHERE n.nspname = 'public' AND p.proname = 'cuenta_cierre_suprimir_perfil_v38'",
                Integer.class)).isOne();
    }
}
