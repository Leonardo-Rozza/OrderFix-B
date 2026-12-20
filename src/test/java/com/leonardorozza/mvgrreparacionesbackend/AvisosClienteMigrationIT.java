package com.leonardorozza.mvgrreparacionesbackend;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V61 on existing data: the state timestamp is backfilled and every ready email already sent becomes a notice. */
@Testcontainers
class AvisosClienteMigrationIT {
    // One database per test: the first one needs a schema that stops at V60.
    @Container
    final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE);

    private static final ZoneId ARGENTINA = ZoneId.of("America/Argentina/Buenos_Aires");

    @Test
    void backfillsTheStateTimestampAndTurnsSentReadyEmailsIntoNotices() {
        DataSource source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        migrate(source, "60");
        JdbcTemplate db = new JdbcTemplate(source);
        long workshop = db.queryForObject("INSERT INTO talleres(nombre) VALUES('Synthetic') RETURNING id", Long.class);
        long customer = db.queryForObject("INSERT INTO clientes(nombre,apellido,telefono,taller_id) VALUES('C','F','1155550000',?) RETURNING id", Long.class, workshop);
        long equipment = db.queryForObject("INSERT INTO equipos(marca,modelo,cliente_id,taller_id) VALUES('M','X',?,?) RETURNING id", Long.class, customer, workshop);

        // Email accepted at 10:00 local (13:00 UTC); the order was edited again days later.
        long emailAceptado = repair(db, equipment, workshop, "COMPLETADO", "2026-12-01 08:00", "2026-12-15 08:00");
        event(db, workshop, emailAceptado, "ACEPTADO", "2026-12-10 12:00+00", "2026-12-10 13:00+00");
        // Edited earlier than the event: updated_at is already the earlier of the two.
        long editadaAntes = repair(db, equipment, workshop, "COMPLETADO", "2026-11-01 08:00", "2026-12-01 00:00");
        event(db, workshop, editadaAntes, "ACEPTADO", "2026-12-10 12:00+00", "2026-12-10 13:00+00");
        // An email that was never sent is not a notice.
        long emailPendiente = repair(db, equipment, workshop, "COMPLETADO", "2026-12-01 08:00", "2026-12-12 08:00");
        event(db, workshop, emailPendiente, "PENDIENTE", "2026-12-12 12:00+00", null);
        long emailIncierto = repair(db, equipment, workshop, "COMPLETADO", "2026-12-01 08:00", "2026-12-13 08:00");
        event(db, workshop, emailIncierto, "INCIERTO", "2026-12-13 12:00+00", null);
        // Already delivered: the historic email still counts as what it was.
        long entregada = repair(db, equipment, workshop, "ENTREGADO", "2026-11-01 08:00", "2026-12-20 08:00");
        event(db, workshop, entregada, "ACEPTADO", "2026-11-10 12:00+00", "2026-11-10 13:00+00");
        long presupuestada = repair(db, equipment, workshop, "PRESUPUESTADO", "2026-12-02 08:00", "2026-12-03 09:30");
        long soloCreada = repair(db, equipment, workshop, "COMPLETADO", "2026-12-04 08:00", null);
        long sinNada = repair(db, equipment, workshop, "COMPLETADO", null, null);
        LocalDateTime antes = LocalDateTime.now(ARGENTINA);

        migrate(source, null);

        assertThat(since(db, emailAceptado)).isEqualTo(local("2026-12-10 09:00"));
        assertThat(since(db, editadaAntes)).isEqualTo(local("2026-12-01 00:00"));
        assertThat(since(db, emailPendiente)).isEqualTo(local("2026-12-12 08:00"));
        assertThat(since(db, emailIncierto)).isEqualTo(local("2026-12-13 08:00"));
        assertThat(since(db, entregada)).isEqualTo(local("2026-12-20 08:00")); // not COMPLETADO: untouched by the email
        assertThat(since(db, presupuestada)).isEqualTo(local("2026-12-03 09:30"));
        assertThat(since(db, soloCreada)).isEqualTo(local("2026-12-04 08:00"));
        // Nothing to go by: "now", in the same local time, never a made-up past and never NULL.
        assertThat(Duration.between(antes, since(db, sinNada)).abs()).isLessThan(Duration.ofMinutes(5));

        List<String> avisos = db.query("""
                SELECT reparacion_id || '|' || estado || '|' || canal || '|' || (usuario_id IS NULL) || '|' || created_at
                  FROM reparacion_avisos ORDER BY reparacion_id""", (rs, n) -> rs.getString(1));
        assertThat(avisos).containsExactly(
                emailAceptado + "|COMPLETADO|EMAIL|true|2026-12-10 10:00:00",
                editadaAntes + "|COMPLETADO|EMAIL|true|2026-12-10 10:00:00",
                entregada + "|COMPLETADO|EMAIL|true|2026-11-10 10:00:00");
        // A backfilled notice is never older than the state it belongs to.
        assertThat(db.queryForObject("""
                SELECT count(*) FROM reparacion_avisos a JOIN reparaciones r ON r.id = a.reparacion_id
                 WHERE r.estado = 'COMPLETADO' AND a.created_at < r.estado_desde""", Integer.class)).isZero();

        // A plain SQL insert (every older fixture does it) still works: the column has a default.
        long plana = db.queryForObject("INSERT INTO reparaciones(descripcion_problema,estado,equipo_id,taller_id) VALUES('F','INGRESADO',?,?) RETURNING id",
                Long.class, equipment, workshop);
        assertThat(since(db, plana)).isNotNull();
        assertThat(db.queryForObject("SELECT is_nullable FROM information_schema.columns WHERE table_name='reparaciones' AND column_name='estado_desde'", String.class)).isEqualTo("NO");
    }

    @Test
    void noticesAreCheckedAndFollowTheirOrder() {
        DataSource source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        migrate(source, null);
        JdbcTemplate db = new JdbcTemplate(source);
        long workshop = db.queryForObject("INSERT INTO talleres(nombre) VALUES('Synthetic notices') RETURNING id", Long.class);
        long other = db.queryForObject("INSERT INTO talleres(nombre) VALUES('Other') RETURNING id", Long.class);
        long customer = db.queryForObject("INSERT INTO clientes(nombre,apellido,telefono,taller_id) VALUES('C','F','1155550000',?) RETURNING id", Long.class, workshop);
        long equipment = db.queryForObject("INSERT INTO equipos(marca,modelo,cliente_id,taller_id) VALUES('M','X',?,?) RETURNING id", Long.class, customer, workshop);
        long repair = repair(db, equipment, workshop, "COMPLETADO", "2026-12-01 08:00", "2026-12-02 08:00");
        long user = db.queryForObject("INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version) VALUES('emp','emp-v61@test.com','x','USER',?,true,true,0) RETURNING id", Long.class, workshop);

        String insert = "INSERT INTO reparacion_avisos(taller_id,reparacion_id,estado,canal,usuario_id,usuario_nombre,created_at)"
                + " VALUES(?,?,'COMPLETADO',?,?,'emp',CURRENT_TIMESTAMP)";
        db.update(insert, workshop, repair, "WHATSAPP", user);
        db.update(insert, workshop, repair, "MANUAL", user);
        assertThatThrownBy(() -> db.update(insert, workshop, repair, "SMS", user))
                .isInstanceOf(DataIntegrityViolationException.class).rootCause().hasMessageContaining("ck_reparacion_avisos_canal");
        // The order must belong to the workshop written on the notice.
        assertThatThrownBy(() -> db.update(insert, other, repair, "MANUAL", user))
                .isInstanceOf(DataIntegrityViolationException.class).rootCause().hasMessageContaining("fk_reparacion_avisos_pertenencia");
        // One ready email per order.
        db.update(insert, workshop, repair, "EMAIL", null);
        assertThatThrownBy(() -> db.update(insert, workshop, repair, "EMAIL", null))
                .isInstanceOf(DataIntegrityViolationException.class).rootCause().hasMessageContaining("uq_reparacion_avisos_email");

        // Removing the user never blocks and keeps the name that was written down.
        db.update("DELETE FROM users WHERE id=?", user);
        assertThat(db.queryForObject("SELECT count(*) FROM reparacion_avisos WHERE usuario_id IS NULL AND usuario_nombre='emp'", Integer.class)).isEqualTo(3);

        // Removing the order takes its notices with it.
        db.update("DELETE FROM reparaciones WHERE id=?", repair);
        assertThat(db.queryForObject("SELECT count(*) FROM reparacion_avisos WHERE reparacion_id=?", Integer.class, repair)).isZero();
    }

    private static LocalDateTime since(JdbcTemplate db, long id) {
        return db.queryForObject("SELECT estado_desde FROM reparaciones WHERE id=?", Timestamp.class, id).toLocalDateTime();
    }

    private static LocalDateTime local(String value) {
        return Timestamp.valueOf(value + ":00").toLocalDateTime();
    }

    private static void event(JdbcTemplate db, long workshop, long repair, String estado, String created, String accepted) {
        db.update("""
                INSERT INTO reparacion_email_eventos(id,taller_id,reparacion_id,evento,estado,created_at,attempt_count,accepted_at)
                VALUES(?,?,?,'COMPLETADO',?,?::timestamptz,?,?::timestamptz)
                """, UUID.randomUUID(), workshop, repair, estado, created, estado.equals("PENDIENTE") ? 0 : 1, accepted);
    }

    private static long repair(JdbcTemplate db, long equipment, long workshop, String estado, String created, String updated) {
        return db.queryForObject("""
                INSERT INTO reparaciones(descripcion_problema,estado,equipo_id,taller_id,created_at,updated_at)
                VALUES('F',?,?,?,?::timestamp,?::timestamp) RETURNING id
                """, Long.class, estado, equipment, workshop, created, updated);
    }

    private static void migrate(DataSource source, String target) {
        var configuration = Flyway.configure().dataSource(source).locations("classpath:db/migration");
        if (target != null) configuration.target(target);
        configuration.load().migrate();
    }
}
