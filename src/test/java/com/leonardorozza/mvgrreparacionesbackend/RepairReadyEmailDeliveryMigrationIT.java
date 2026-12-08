package com.leonardorozza.mvgrreparacionesbackend;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/** Real PostgreSQL delivery metadata; no application, scheduler or mail transport starts. */
@Testcontainers
class RepairReadyEmailDeliveryMigrationIT {
    @Container static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:16.14-alpine")
            .withDatabaseName("ready_email_delivery_migration").withUsername("owner").withPassword("synthetic")
            .withLabel("ordenfix.proof", "repair-ready-email-e2m");

    @Test void deliveryMetadataIsDurableAndOldCaptureInsertRemainsValid() {
        var source = new DriverManagerDataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());
        var jdbc = new JdbcTemplate(source);
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema='public' AND table_name='reparacion_email_eventos'", String.class))
                .contains("attempt_count", "available_at", "lease_token", "lease_until", "accepted_at", "updated_at");
        long workshop = jdbc.queryForObject("INSERT INTO talleres(nombre) VALUES('Synthetic delivery') RETURNING id", Long.class);
        long customer = jdbc.queryForObject("INSERT INTO clientes(nombre,apellido,telefono,taller_id) VALUES('Fixture','Client','123',?) RETURNING id", Long.class, workshop);
        long equipment = jdbc.queryForObject("INSERT INTO equipos(marca,modelo,cliente_id,taller_id) VALUES('Fixture','Device',?,?) RETURNING id", Long.class, customer, workshop);
        long repair = jdbc.queryForObject("INSERT INTO reparaciones(descripcion_problema,estado,equipo_id,taller_id) VALUES('Fixture','COMPLETADO',?,?) RETURNING id", Long.class, equipment, workshop);
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO reparacion_email_eventos(id,taller_id,reparacion_id,evento,estado,created_at) VALUES(?,?,?,'COMPLETADO','PENDIENTE',CURRENT_TIMESTAMP)", id, workshop, repair);
        assertThat(jdbc.queryForObject("SELECT attempt_count FROM reparacion_email_eventos WHERE id=?", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT available_at IS NOT NULL AND updated_at IS NOT NULL AND lease_token IS NULL AND lease_until IS NULL AND accepted_at IS NULL FROM reparacion_email_eventos WHERE id=?", Boolean.class, id)).isTrue();
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema='public' AND table_name='reparacion_email_eventos'", String.class))
                .containsExactlyInAnyOrder("id","taller_id","reparacion_id","evento","estado","created_at","attempt_count","available_at","lease_token","lease_until","accepted_at","updated_at");
        var transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
        for (String invalid : List.of(
                "attempt_count=-1", "attempt_count=11", "estado='UNKNOWN'", "evento='ENTREGADO'",
                "estado='EN_CURSO',attempt_count=1", "lease_token=gen_random_uuid()", "lease_until=CURRENT_TIMESTAMP+INTERVAL '1 minute'",
                "estado='ACEPTADO',attempt_count=1", "accepted_at=CURRENT_TIMESTAMP", "estado='FALLO_PREVIO'", "estado='INCIERTO'")) {
            transaction.executeWithoutResult(status -> {
                assertThatThrownBy(() -> jdbc.update("UPDATE reparacion_email_eventos SET " + invalid + " WHERE id=?", id)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
                status.setRollbackOnly();
            });
        }
        for (String valid : List.of(
                "estado='SIN_EMAIL'", "estado='FALLO_PREVIO',attempt_count=1", "estado='INCIERTO',attempt_count=1",
                "estado='EN_CURSO',attempt_count=1,lease_token=gen_random_uuid(),lease_until=CURRENT_TIMESTAMP+INTERVAL '2 minutes'",
                "estado='ACEPTADO',attempt_count=1,accepted_at=CURRENT_TIMESTAMP")) {
            transaction.executeWithoutResult(status -> {
                assertThat(jdbc.update("UPDATE reparacion_email_eventos SET " + valid + " WHERE id=?", id)).isEqualTo(1);
                status.setRollbackOnly();
            });
        }
        assertThat(jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE schemaname='public' AND tablename='reparacion_email_eventos'", String.class))
                .contains("idx_reparacion_email_pending", "idx_reparacion_email_lease_expiry");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reparacion_email_eventos", Integer.class)).isEqualTo(1);
    }
}
