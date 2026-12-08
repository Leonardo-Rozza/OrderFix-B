package com.leonardorozza.mvgrreparacionesbackend;

import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureEffects;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureGate;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureStore;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/** Real V39-to-V40 and clean-install accreditation on disposable PostgreSQL 16. */
@Testcontainers
class CobroOperationMigrationIT {
    @Container
    static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:16.14-alpine")
            .withDatabaseName("ordenfix_charge_operation")
            .withUsername("owner").withPassword("synthetic-charge-operation");

    @Test
    void upgradePreservesLegacyAndAnnulledChargesIncludingRestrictedWorkshopStorageIdentity() {
        DataSource source = database("charge_before_v40");
        JdbcTemplate jdbc = new JdbcTemplate(source);
        migrate(source, "39").migrate();
        long open = workshop(jdbc), closed = workshop(jdbc);
        long openRepair = repair(jdbc, open), closedRepair = repair(jdbc, closed);
        legacyCharge(jdbc, open, openRepair);
        annul(jdbc, legacyCharge(jdbc, open, openRepair), owner(jdbc, open));
        legacyCharge(jdbc, closed, closedRepair);
        annul(jdbc, legacyCharge(jdbc, closed, closedRepair), owner(jdbc, closed));
        restrict(jdbc, source, closed);
        List<String> rowsBefore = chargeRows(jdbc);
        List<String> workshopsBefore = jdbc.queryForList(
                "SELECT to_jsonb(t)::text FROM talleres t ORDER BY id", String.class);
        List<String> guardsBefore = guards(jdbc);
        assertThat(jdbc.queryForObject("SELECT cierre_estado FROM talleres WHERE id=?", String.class, closed))
                .isEqualTo("RESTRINGIDO");
        assertThatThrownBy(() -> jdbc.update("UPDATE cobros SET observaciones='prohibited' WHERE taller_id=?", closed))
                .isInstanceOf(DataAccessException.class);

        Flyway flyway = migrate(source, "40");
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(chargeRows(jdbc)).as("all historic fields, xmin and ctid remain unchanged").isEqualTo(rowsBefore);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cobros WHERE operacion_id IS NULL", Integer.class))
                .isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cobros WHERE anulado_at IS NOT NULL", Integer.class))
                .isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT to_jsonb(t)::text FROM talleres t ORDER BY id", String.class))
                .isEqualTo(workshopsBefore);
        assertThat(guards(jdbc)).isEqualTo(guardsBefore);
        assertThat(jdbc.queryForObject("SHOW session_replication_role", String.class)).isEqualTo("origin");
        assertThatThrownBy(() -> charge(jdbc, closed, closedRepair, UUID.randomUUID()))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE cobros SET operacion_id=? WHERE taller_id=?", UUID.randomUUID(), closed))
                .isInstanceOf(DataAccessException.class);
        assertSchema(jdbc);
        assertOperationSemantics(jdbc, open, openRepair);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }

    @Test
    void cleanInstallAllowsLegacyNullsButRejectsScopedOperationReuseIncludingAnnulledCharges() {
        DataSource source = database("charge_clean_v40");
        JdbcTemplate jdbc = new JdbcTemplate(source);
        Flyway flyway = migrate(source, "40");
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(40);
        System.out.println("V40 Flyway checksum=" + jdbc.queryForObject(
                "SELECT checksum FROM flyway_schema_history WHERE version='40' AND success", Integer.class));
        assertSchema(jdbc);
        long workshop = workshop(jdbc);
        assertOperationSemantics(jdbc, workshop, repair(jdbc, workshop));
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }

    private static void assertSchema(JdbcTemplate jdbc) {
        assertThat(jdbc.queryForMap("""
                SELECT data_type, is_nullable, column_default FROM information_schema.columns
                WHERE table_schema='public' AND table_name='cobros' AND column_name='operacion_id'
                """))
                .containsEntry("data_type", "uuid").containsEntry("is_nullable", "YES")
                .containsEntry("column_default", null);
        assertThat(jdbc.queryForMap("""
                SELECT pg_get_constraintdef(c.oid) AS definition, c.condeferrable, c.condeferred,
                       i.indisunique, i.indimmediate, i.indisvalid, i.indnullsnotdistinct,
                       i.indpred IS NULL AS no_predicate, i.indexprs IS NULL AS no_expression
                FROM pg_constraint c JOIN pg_index i ON i.indexrelid=c.conindid
                WHERE c.conrelid='public.cobros'::regclass
                  AND c.conname='uq_cobros_taller_reparacion_operacion'
                """))
                .containsEntry("definition", "UNIQUE (taller_id, reparacion_id, operacion_id)")
                .containsEntry("condeferrable", false).containsEntry("condeferred", false)
                .containsEntry("indisunique", true).containsEntry("indimmediate", true)
                .containsEntry("indisvalid", true).containsEntry("indnullsnotdistinct", false)
                .containsEntry("no_predicate", true).containsEntry("no_expression", true);
    }

    private static void assertOperationSemantics(JdbcTemplate jdbc, long workshop, long repair) {
        long legacyOne = legacyCharge(jdbc, workshop, repair);
        long legacyTwo = legacyCharge(jdbc, workshop, repair);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cobros WHERE id IN (?,?) AND operacion_id IS NULL",
                Integer.class, legacyOne, legacyTwo)).isEqualTo(2);
        UUID operation = UUID.randomUUID();
        long first = charge(jdbc, workshop, repair, operation);
        assertDuplicate(jdbc, workshop, repair, operation);
        long otherRepair = repair(jdbc, workshop);
        charge(jdbc, workshop, otherRepair, operation);
        long otherWorkshop = workshop(jdbc);
        charge(jdbc, otherWorkshop, repair(jdbc, otherWorkshop), operation);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cobros WHERE operacion_id=?", Integer.class, operation))
                .isEqualTo(3);
        annul(jdbc, first, owner(jdbc, workshop));
        assertDuplicate(jdbc, workshop, repair, operation);
        assertThat(jdbc.queryForObject("SELECT operacion_id FROM cobros WHERE id=?", UUID.class, first))
                .isEqualTo(operation);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cobros WHERE taller_id=? AND reparacion_id=? AND operacion_id=?",
                Integer.class, workshop, repair, operation)).isEqualTo(1);
    }

    private static void assertDuplicate(JdbcTemplate jdbc, long workshop, long repair, UUID operation) {
        Throwable failure = catchThrowable(() -> charge(jdbc, workshop, repair, operation));
        assertThat(failure).isInstanceOf(DataAccessException.class);
        PSQLException sql = (PSQLException) ((DataAccessException) failure).getMostSpecificCause();
        assertThat(sql.getSQLState()).isEqualTo("23505");
        assertThat(sql.getServerErrorMessage().getConstraint()).isEqualTo("uq_cobros_taller_reparacion_operacion");
    }

    private static DataSource database(String name) {
        DataSource admin = new DriverManagerDataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());
        new JdbcTemplate(admin).execute("CREATE DATABASE " + name);
        return new DriverManagerDataSource(PG.getJdbcUrl().replace("/" + PG.getDatabaseName(), "/" + name),
                PG.getUsername(), PG.getPassword());
    }

    private static Flyway migrate(DataSource source, String version) {
        return Flyway.configure().dataSource(source).locations("classpath:db/migration").target(version).load();
    }

    private static List<String> chargeRows(JdbcTemplate jdbc) {
        return jdbc.queryForList("SELECT (to_jsonb(c)-'operacion_id')::text||':'||xmin::text||':'||ctid::text FROM cobros c ORDER BY id",
                String.class);
    }

    private static List<String> guards(JdbcTemplate jdbc) {
        return jdbc.queryForList("SELECT tgname||':'||tgenabled::text||':'||pg_get_triggerdef(oid) FROM pg_trigger WHERE tgrelid='cobros'::regclass ORDER BY tgname",
                String.class);
    }

    private static long workshop(JdbcTemplate jdbc) {
        return jdbc.queryForObject("INSERT INTO talleres(nombre) VALUES('Synthetic workshop') RETURNING id", Long.class);
    }

    private static long repair(JdbcTemplate jdbc, long workshop) {
        long client = jdbc.queryForObject("INSERT INTO clientes(nombre,apellido,telefono,taller_id) VALUES('Synthetic','Client',?,?) RETURNING id",
                Long.class, UUID.randomUUID().toString().substring(0, 12), workshop);
        long equipment = jdbc.queryForObject("INSERT INTO equipos(marca,modelo,cliente_id,taller_id) VALUES('Synthetic','Equipment',?,?) RETURNING id",
                Long.class, client, workshop);
        return jdbc.queryForObject("INSERT INTO reparaciones(descripcion_problema,estado,equipo_id,taller_id,precio_final) VALUES('Synthetic repair','INGRESADO',?,?,1000) RETURNING id",
                Long.class, equipment, workshop);
    }

    private static long owner(JdbcTemplate jdbc, long workshop) {
        var existing = jdbc.queryForList("SELECT id FROM users WHERE taller_id=? AND role='ADMIN'", Long.class, workshop);
        if (!existing.isEmpty()) return existing.getFirst();
        return jdbc.queryForObject("INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version) VALUES(?,?,'fixture','ADMIN',?,true,true,0) RETURNING id",
                Long.class, UUID.randomUUID().toString(), UUID.randomUUID() + "@synthetic.invalid", workshop);
    }

    private static long legacyCharge(JdbcTemplate jdbc, long workshop, long repair) {
        return jdbc.queryForObject("INSERT INTO cobros(taller_id,reparacion_id,monto,metodo,referencia,observaciones,created_at) VALUES(?,?,100,'EFECTIVO','synthetic-reference','Synthetic charge',CURRENT_TIMESTAMP) RETURNING id",
                Long.class, workshop, repair);
    }

    private static long charge(JdbcTemplate jdbc, long workshop, long repair, UUID operation) {
        return jdbc.queryForObject("INSERT INTO cobros(taller_id,reparacion_id,monto,metodo,operacion_id,created_at) VALUES(?,?,100,'EFECTIVO',?,CURRENT_TIMESTAMP) RETURNING id",
                Long.class, workshop, repair, operation);
    }

    private static void annul(JdbcTemplate jdbc, long charge, long owner) {
        jdbc.update("UPDATE cobros SET anulado_at=CURRENT_TIMESTAMP,anulado_por_id=?,motivo_anulacion='Synthetic correction' WHERE id=?",
                owner, charge);
    }

    /** V34 consumer protocol, with all closure guards active during the upgrade fixture. */
    private static void restrict(JdbcTemplate jdbc,DataSource source,long workshop) {
        long user = owner(jdbc, workshop);
        var transaction=new TransactionTemplate(new DataSourceTransactionManager(source));
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.executeWithoutResult(status->{
            new WorkshopClosureGate(jdbc).lockExclusive(workshop);
            Clock clock=Clock.fixed(Instant.now().truncatedTo(ChronoUnit.MICROS),ZoneOffset.UTC);
            UUID reference=UUID.randomUUID();String proof="a".repeat(64);
            jdbc.update("""
                    INSERT INTO cuenta_cierre_confirmaciones(token_hash,user_id,taller_id,token_version,session_hash,proposito,
                        operacion_id,cierre_referencia,cierre_version,creada_en,expira_en)
                    VALUES(?,?,?,0,?,'CERRAR',?,?,0,?,?)
                    """,proof,user,workshop,"b".repeat(64),reference,reference,Timestamp.from(clock.instant()),Timestamp.from(clock.instant().plusSeconds(120)));
            jdbc.update("UPDATE cuenta_cierre_confirmaciones SET usada_en=? WHERE token_hash=?",Timestamp.from(clock.instant()),proof);
            var receipt=new WorkshopClosureStore(jdbc,clock).restrict(workshop,user,reference);
            jdbc.update("""
                    INSERT INTO cuenta_cierre_operaciones(operacion_id,taller_id,user_id,proposito,cierre_referencia,cierre_version,
                        request_digest,proof_hash,estado_resultante,politica,confirmado_en,reversible_hasta,eliminacion_prevista_en,registrada_en)
                    VALUES(?,?,?,'CERRAR',?,1,?,?,'RESTRINGIDO','ordenfix-cierre/1',?,?,?,?)
                    """,reference,workshop,user,reference,"c".repeat(64),proof,Timestamp.from(receipt.confirmedAt()),
                    Timestamp.from(receipt.reversibleUntil()),Timestamp.from(receipt.deletionExpectedBy()),Timestamp.from(clock.instant()));
            new WorkshopClosureEffects(jdbc).enqueueClose(reference,reference,workshop,user,clock.instant());
        });
    }
}
