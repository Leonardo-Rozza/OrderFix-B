package com.leonardorozza.mvgrreparacionesbackend;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.sql.Date;

import static org.assertj.core.api.Assertions.assertThat;

/** V48 completes missing intake and delivery dates without touching dates that are already set (synthetic data). */
@Testcontainers
class FechasReparacionBackfillMigrationIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE);

    @Test
    void backfillsOnlyMissingDatesFromTheBestEvidence() {
        DataSource source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        migrate(source, "47");
        JdbcTemplate db = new JdbcTemplate(source);
        long workshop = db.queryForObject("INSERT INTO talleres(nombre) VALUES('Synthetic') RETURNING id", Long.class);
        long customer = db.queryForObject("INSERT INTO clientes(nombre,apellido,telefono,taller_id) VALUES('C','F','p',?) RETURNING id", Long.class, workshop);
        long equipment = db.queryForObject("INSERT INTO equipos(marca,modelo,cliente_id,taller_id) VALUES('M','X',?,?) RETURNING id", Long.class, customer, workshop);

        long sinFechas = repair(db, equipment, workshop, "ENTREGADO", null, null, "2026-03-01 10:00", "2026-03-09 18:00", "2026-03-08 12:00");
        long sinConformidad = repair(db, equipment, workshop, "ENTREGADO", null, null, "2026-04-01 10:00", "2026-04-20 09:00", null);
        long soloCreada = repair(db, equipment, workshop, "ENTREGADO", null, null, "2026-05-02 23:30", null, null);
        long conFechas = repair(db, equipment, workshop, "ENTREGADO", "2026-01-05", "2026-01-15", "2026-03-01 10:00", "2026-03-09 18:00", "2026-03-08 12:00");
        long abierta = repair(db, equipment, workshop, "EN_PROCESO", null, null, "2026-06-01 10:00", "2026-06-02 10:00", null);
        long cercaDeMedianoche = repair(db, equipment, workshop, "ENTREGADO", null, null, "2026-07-10 23:59", "2026-07-12 08:00", "2026-07-10 23:59:59");
        long madrugadaUtc = repair(db, equipment, workshop, "ENTREGADO", null, null, "2026-07-10 02:30", "2026-07-10 02:45", "2026-07-10 02:30");
        long sinAuditoria = repair(db, equipment, workshop, "ENTREGADO", null, null, null, null, null);

        migrate(source, null);

        // 23:59 UTC es 20:59 en Argentina: el mismo día. Las 02:30 UTC son las 23:30 del día anterior allá.
        assertThat(dates(db, cercaDeMedianoche)).containsExactly(Date.valueOf("2026-07-10"), Date.valueOf("2026-07-10"));
        assertThat(dates(db, madrugadaUtc)).containsExactly(Date.valueOf("2026-07-09"), Date.valueOf("2026-07-09"));

        assertThat(dates(db, sinFechas)).containsExactly(Date.valueOf("2026-03-01"), Date.valueOf("2026-03-08"));
        // Sin conformidad no hay prueba de la entrega: updated_at puede ser posterior, así que queda vacía.
        assertThat(dates(db, sinConformidad)).containsExactly(Date.valueOf("2026-04-01"), null);
        assertThat(dates(db, soloCreada)).containsExactly(Date.valueOf("2026-05-02"), null);
        // Lo cargado por el taller no se pisa.
        assertThat(dates(db, conFechas)).containsExactly(Date.valueOf("2026-01-05"), Date.valueOf("2026-01-15"));
        // Una orden abierta recibe ingreso pero nunca fecha de entrega.
        assertThat(dates(db, abierta)).containsExactly(Date.valueOf("2026-06-01"), null);
        // Sin ninguna evidencia no se inventa una fecha.
        assertThat(dates(db, sinAuditoria)).containsExactly(null, null);
    }

    private static java.util.List<Date> dates(JdbcTemplate db, long id) {
        return db.query("SELECT fecha_ingreso, fecha_entrega FROM reparaciones WHERE id=?",
                (rs, n) -> java.util.Arrays.asList(rs.getDate(1), rs.getDate(2)), id).getFirst();
    }

    private static long repair(JdbcTemplate db, long equipment, long workshop, String estado, String ingreso, String entrega,
                               String created, String updated, String conformidad) {
        return db.queryForObject("""
                INSERT INTO reparaciones(descripcion_problema,estado,equipo_id,taller_id,fecha_ingreso,fecha_entrega,
                                         created_at,updated_at,fecha_conformidad_entrega)
                VALUES('F',?,?,?,?::date,?::date,?::timestamp,?::timestamp,?::timestamp) RETURNING id
                """, Long.class, estado, equipment, workshop, ingreso, entrega, created, updated, conformidad);
    }

    private static void migrate(DataSource source, String target) {
        var configuration = Flyway.configure().dataSource(source).locations("classpath:db/migration");
        if (target != null) configuration.target(target);
        configuration.load().migrate();
    }
}
