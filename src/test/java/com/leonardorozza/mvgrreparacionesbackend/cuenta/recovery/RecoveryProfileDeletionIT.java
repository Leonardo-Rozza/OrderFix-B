package com.leonardorozza.mvgrreparacionesbackend.cuenta.recovery;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;

import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureGate;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.OffsetDateTime;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.ArrayList;
import java.util.UUID;

import static com.leonardorozza.mvgrreparacionesbackend.cuenta.recovery.RecoveryCheckpoint.*;
import static com.leonardorozza.mvgrreparacionesbackend.cuenta.recovery.RecoveryCheckpointComparison.*;
import static org.assertj.core.api.Assertions.*;

/** Real PostgreSQL logical restoration, synthetic profiles only; no application or provider starts. */
@Testcontainers
@Timeout(120)
class RecoveryProfileDeletionIT {
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("profile_recovery").withUsername("fixture").withPassword("fixture-password")
            .withCreateContainerCmdModifier(command -> command.getHostConfig().withPortBindings(
                    new PortBinding(Ports.Binding.bindIp("127.0.0.1"), ExposedPort.tcp(5432))));
    Database source;
    final UUID environment = UUID.randomUUID();

    @BeforeEach void database() throws Exception {
        assertThat(POSTGRES.getContainerInfo().getNetworkSettings().getPorts().getBindings().get(ExposedPort.tcp(5432)))
                .isNotEmpty().allSatisfy(binding -> assertThat(binding.getHostIp()).isEqualTo("127.0.0.1"));
        source = freshDatabase();
        Flyway.configure().dataSource(source.jdbc().getDataSource()).locations("classpath:db/migration")
                .target("38").load().migrate();
    }

    @Test void portableV38ProfilesSurviveRepeatedLogicalRestore() throws Exception {
        Actor actor = actor();
        suppress(actor);
        Database restored = restore(source);
        Database twice = restore(restored);
        String migrated = fingerprint(source), rebuilt = fingerprint(restored);
        // Diagnostic metadata only; root freezes both exact profiles from this synthetic fixture.
        System.out.println("RECOVERY_V38_MIGRATED=" + migrated);
        System.out.println("RECOVERY_V38_RESTORED=" + rebuilt);
        assertThat(migrated).isEqualTo(RecoveryReadSchemaPreflight.MIGRATED_V38);
        assertThat(rebuilt).isEqualTo(RecoveryReadSchemaPreflight.RESTORED_V38);
        assertThat(fingerprint(twice)).isEqualTo(rebuilt);
        Snapshot expected = capture(source);
        assertThat(expected.formatVersion()).isEqualTo(2);
        assertThat(expected.workshops().getFirst().surfaces().get(Surface.PROFILE_DELETIONS).rows()).isEqualTo(1);
        assertThat(compare(expected, capture(restored)).status()).isEqualTo(Status.MATCH);
        assertThat(compare(expected, capture(twice)).status()).isEqualTo(Status.MATCH);
        assertThat(source.jdbc().queryForObject("SELECT count(*) FROM cuenta_perfil_baja_contextos", Long.class)).isZero();
    }

    @ParameterizedTest(name = "V38 recovery collate={0}, ctype={1}")
    @CsvSource({"C,C,true", "en_US.utf8,en_US.utf8,true", "C,en_US.utf8,false"})
    void acceptsOnlyAccreditedLocalesAfterMigrationAndRestore(
            String collate, String ctype, boolean accredited) throws Exception {
        Database migrated = freshDatabase(collate, ctype);
        Flyway.configure().dataSource(migrated.jdbc().getDataSource()).locations("classpath:db/migration")
                .target("38").load().migrate();
        Database restored = restore(migrated);
        for (Database database : List.of(migrated, restored)) {
            System.out.println("RECOVERY_V38_" + collate + "_" + ctype + "_"
                    + (database == migrated ? "MIGRATED=" : "RESTORED=") + fingerprint(database));
            assertThat(database.jdbc().queryForObject(
                    "SELECT datcollate FROM pg_database WHERE datname=current_database()", String.class))
                    .isEqualTo(collate);
            assertThat(database.jdbc().queryForObject(
                    "SELECT datctype FROM pg_database WHERE datname=current_database()", String.class))
                    .isEqualTo(ctype);
            if (!accredited) {
                assertThatThrownBy(() -> capture(database)).isInstanceOf(RecoverySnapshotReader.Rejected.class);
            } else {
                assertThat(capture(database).formatVersion()).isEqualTo(2);
            }
        }
    }

    @ParameterizedTest(name = "V39 recovery collate={0}, ctype={1}")
    @CsvSource({"C,C,true", "en_US.utf8,en_US.utf8,true", "C,en_US.utf8,false"})
    void expandedCatalogPreservesRecoveryAfterLogicalRestore(
            String collate, String ctype, boolean accredited) throws Exception {
        Database migrated = freshDatabase(collate, ctype);
        Flyway.configure().dataSource(migrated.jdbc().getDataSource()).locations("classpath:db/migration")
                .target("39").load().migrate();
        Database restored = restore(migrated);
        for (Database database : List.of(migrated, restored)) {
            System.out.println("RECOVERY_V39_" + collate + "_" + ctype + "_"
                    + (database == migrated ? "MIGRATED=" : "RESTORED=") + fingerprint(database));
        }
        if (!accredited) {
            for (Database database : List.of(migrated, restored))
                assertThatThrownBy(() -> capture(database)).isInstanceOf(RecoverySnapshotReader.Rejected.class);
        } else {
            Snapshot expected = capture(migrated);
            assertThat(expected.formatVersion()).isEqualTo(2);
            assertThat(compare(expected, capture(restored)).status()).isEqualTo(Status.MATCH);
            migrated.jdbc().execute("ALTER TABLE equipos DROP CONSTRAINT ck_equipos_tipo");
            assertThatThrownBy(() -> capture(migrated)).isInstanceOf(RecoverySnapshotReader.Rejected.class);
        }
    }

    @ParameterizedTest(name = "V40 recovery collate={0}, ctype={1}")
    @CsvSource({"C,C,true", "en_US.utf8,en_US.utf8,true", "C,en_US.utf8,false"})
    void chargeOperationsPreserveRecoveryAfterLogicalRestore(
            String collate, String ctype, boolean accredited) throws Exception {
        Database migrated = freshDatabase(collate, ctype);
        Flyway.configure().dataSource(migrated.jdbc().getDataSource()).locations("classpath:db/migration")
                .target("40").load().migrate();
        UUID operation = UUID.randomUUID();
        long workshop = migrated.jdbc().queryForObject("INSERT INTO talleres(nombre) VALUES('Synthetic charge workshop') RETURNING id", Long.class);
        long client = migrated.jdbc().queryForObject("INSERT INTO clientes(nombre,apellido,telefono,taller_id) VALUES('Client','Fixture','123',?) RETURNING id", Long.class, workshop);
        long equipment = migrated.jdbc().queryForObject("INSERT INTO equipos(marca,modelo,cliente_id,taller_id) VALUES('Brand','Model',?,?) RETURNING id", Long.class, client, workshop);
        long repair = migrated.jdbc().queryForObject("INSERT INTO reparaciones(descripcion_problema,estado,equipo_id,taller_id) VALUES('Failure','INGRESADO',?,?) RETURNING id", Long.class, equipment, workshop);
        migrated.jdbc().update("INSERT INTO cobros(reparacion_id,taller_id,monto,metodo,operacion_id) VALUES(?,?,10,'EFECTIVO',?)", repair, workshop, operation);
        Database restored = restore(migrated);
        for (Database database : List.of(migrated, restored)) {
            System.out.println("RECOVERY_V40_" + collate + "_" + ctype + "_"
                    + (database == migrated ? "MIGRATED=" : "RESTORED=") + fingerprint(database));
        }
        if (!accredited) {
            for (Database database : List.of(migrated, restored))
                assertThatThrownBy(() -> capture(database)).isInstanceOf(RecoverySnapshotReader.Rejected.class);
        } else {
            Snapshot expected = capture(migrated);
            assertThat(expected.formatVersion()).isEqualTo(2);
            assertThat(compare(expected, capture(restored)).status()).isEqualTo(Status.MATCH);
            assertThat(restored.jdbc().queryForObject("SELECT operacion_id FROM cobros", UUID.class)).isEqualTo(operation);
            restored.jdbc().update("UPDATE cobros SET operacion_id=?", UUID.randomUUID());
            assertThat(compare(expected, capture(restored)).status()).isNotEqualTo(Status.MATCH);
            migrated.jdbc().execute("ALTER TABLE cobros DROP CONSTRAINT uq_cobros_taller_reparacion_operacion");
            assertThatThrownBy(() -> capture(migrated)).isInstanceOf(RecoverySnapshotReader.Rejected.class);
        }
    }

    @ParameterizedTest(name = "V41 recovery collate={0}, ctype={1}")
    @CsvSource({"C,C,true", "en_US.utf8,en_US.utf8,true", "C,en_US.utf8,false"})
    void repairReadyEventsPreserveRecoveryAfterLogicalRestore(
            String collate, String ctype, boolean accredited) throws Exception {
        Database migrated = freshDatabase(collate, ctype);
        Flyway.configure().dataSource(migrated.jdbc().getDataSource()).locations("classpath:db/migration")
                .target("41").load().migrate();
        source = migrated;
        Actor actor = actor();
        suppress(actor);
        Database restored = restore(migrated);
        Database twice = restore(restored);
        recordV41Profile(migrated, collate + "_" + ctype + "_MIGRATED");
        recordV41Profile(restored, collate + "_" + ctype + "_RESTORED");
        assertThat(fingerprint(twice)).isEqualTo(fingerprint(restored));
        if (!accredited) {
            for (Database database : List.of(migrated, restored, twice))
                assertThatThrownBy(() -> capture(database)).isInstanceOf(RecoverySnapshotReader.Rejected.class)
                        .hasNoCause();
        } else {
            assertThat(fingerprint(migrated)).isEqualTo("C".equals(collate)
                    ? RecoveryReadSchemaPreflight.MIGRATED_V41_C : RecoveryReadSchemaPreflight.MIGRATED_V41);
            assertThat(fingerprint(restored)).isEqualTo("C".equals(collate)
                    ? RecoveryReadSchemaPreflight.RESTORED_V41_C : RecoveryReadSchemaPreflight.RESTORED_V41);
            assertThatCode(() -> capture(migrated)).as("an exact migrated V41 profile supports recovery")
                    .doesNotThrowAnyException();
            Snapshot expected = capture(migrated);
            assertThat(expected.formatVersion()).isEqualTo(2);
            assertThat(expected.workshops().getFirst().surfaces().keySet()).containsExactlyInAnyOrderElementsOf(surfaces(2));
            assertThat(expected.workshops().getFirst().surfaces().get(Surface.PROFILE_DELETIONS).rows()).isEqualTo(1);
            assertThat(compare(expected, capture(restored)).status()).isEqualTo(Status.MATCH);
            assertThat(compare(expected, capture(twice)).status()).isEqualTo(Status.MATCH);
        }
    }

    @ParameterizedTest(name = "V41 strict recovery locale={0}, restored={1}")
    @CsvSource({"C,false", "C,true", "en_US.utf8,false", "en_US.utf8,true"})
    void v41RecoveryRejectsCatalogAclAndHistoryDrift(String locale, boolean logicalRestore) throws Exception {
        Database migrated = freshDatabase(locale, locale);
        Flyway.configure().dataSource(migrated.jdbc().getDataSource()).locations("classpath:db/migration")
                .target("41").load().migrate();
        Database baseline = logicalRestore ? restore(migrated) : migrated;
        capture(baseline);
        String approved = fingerprint(baseline);
        for (String change : List.of("COLUMN", "COLUMN_ACL", "OWNER", "ACL", "CHECK", "FOREIGN_KEY",
                "REPAIR_KEY", "EVENT_KEY", "INDEX", "RI_TRIGGER", "TRIGGER", "RLS", "RULE", "UNEXPECTED_RELATION",
                "LEGACY_CHECK", "HISTORY_MISSING", "HISTORY_CHECKSUM", "HISTORY_SCRIPT", "HISTORY_FAILED",
                "HISTORY_FUTURE", "HISTORY_DUPLICATE")) {
            Database corrupted = cloneDatabase(baseline);
            List<String> statements = switch (change) {
                case "COLUMN" -> List.of("ALTER TABLE reparacion_email_eventos ALTER COLUMN evento TYPE varchar(21)");
                case "COLUMN_ACL" -> List.of("GRANT SELECT (estado) ON reparacion_email_eventos TO PUBLIC");
                case "OWNER" -> List.of("ALTER TABLE reparacion_email_eventos OWNER TO pg_database_owner");
                case "ACL" -> List.of("GRANT SELECT ON reparacion_email_eventos TO PUBLIC");
                case "CHECK" -> List.of("ALTER TABLE reparacion_email_eventos DROP CONSTRAINT reparacion_email_eventos_estado_check");
                case "FOREIGN_KEY" -> List.of("ALTER TABLE reparacion_email_eventos DROP CONSTRAINT fk_reparacion_email_pertenencia");
                case "REPAIR_KEY" -> List.of("ALTER TABLE reparaciones DROP CONSTRAINT uq_reparaciones_id_taller CASCADE");
                case "EVENT_KEY" -> List.of("ALTER TABLE reparacion_email_eventos DROP CONSTRAINT uq_reparacion_email_evento");
                case "INDEX" -> List.of("CREATE INDEX unexpected_recovery_event_index ON reparacion_email_eventos (estado)");
                case "RI_TRIGGER" -> List.of("ALTER TABLE reparacion_email_eventos DISABLE TRIGGER ALL");
                case "TRIGGER" -> List.of("CREATE TRIGGER unexpected_event_trigger BEFORE INSERT ON reparacion_email_eventos FOR EACH ROW EXECUTE FUNCTION public.cuenta_borrado_contexto_vacio_v37()");
                case "RLS" -> List.of("ALTER TABLE reparacion_email_eventos ENABLE ROW LEVEL SECURITY");
                case "RULE" -> List.of("CREATE RULE unexpected_recovery_event_rule AS ON DELETE TO reparacion_email_eventos DO ALSO SELECT 1");
                case "UNEXPECTED_RELATION" -> List.of("CREATE TABLE unexpected_recovery_relation (id bigint)");
                case "LEGACY_CHECK" -> List.of("ALTER TABLE equipos DROP CONSTRAINT ck_equipos_tipo");
                case "HISTORY_MISSING" -> List.of("DELETE FROM flyway_schema_history WHERE version='41'");
                case "HISTORY_CHECKSUM" -> List.of("UPDATE flyway_schema_history SET checksum=checksum+1 WHERE version='41'");
                case "HISTORY_SCRIPT" -> List.of("UPDATE flyway_schema_history SET script='V41__synthetic_drift.sql' WHERE version='41'");
                case "HISTORY_FAILED" -> List.of("UPDATE flyway_schema_history SET success=false WHERE version='41'");
                case "HISTORY_FUTURE" -> List.of("UPDATE flyway_schema_history SET version='42' WHERE version='41'");
                case "HISTORY_DUPLICATE" -> List.of("""
                        INSERT INTO flyway_schema_history(installed_rank,version,description,type,script,checksum,
                          installed_by,installed_on,execution_time,success)
                        SELECT 42,version,description,type,script,checksum,installed_by,installed_on,execution_time,success
                        FROM flyway_schema_history WHERE version='41'
                        """);
                default -> throw new AssertionError(change);
            };
            statements.forEach(corrupted.jdbc()::execute);
            assertThat(fingerprint(corrupted)).as(change).isNotEqualTo(approved);
            String before = physical(corrupted);
            assertThatThrownBy(() -> capture(corrupted)).as(change)
                    .isInstanceOfSatisfying(RecoverySnapshotReader.Rejected.class,
                            failure -> assertThat(failure.code()).isEqualTo(RecoverySnapshotReader.Rejected.Code.UNAVAILABLE))
                    .hasNoCause();
            assertThat(physical(corrupted)).as("rejected capture is read-only: " + change).isEqualTo(before);
        }
    }

    @ParameterizedTest(name = "V41 recovery order locale={0}, restored={1}, drift={2}")
    @CsvSource({"C,false,REORDER", "C,true,REORDER", "en_US.utf8,false,REORDER", "en_US.utf8,true,REORDER",
            "C,false,V41_NOT_LATEST", "C,true,V41_NOT_LATEST", "en_US.utf8,false,V41_NOT_LATEST", "en_US.utf8,true,V41_NOT_LATEST",
            "C,false,OLDER_TAIL", "C,true,OLDER_TAIL", "en_US.utf8,false,OLDER_TAIL", "en_US.utf8,true,OLDER_TAIL"})
    void v41RecoveryRejectsRankOnlyHistoryDrift(String locale, boolean logicalRestore, String change) throws Exception {
        Database migrated = freshDatabase(locale, locale);
        Flyway.configure().dataSource(migrated.jdbc().getDataSource()).locations("classpath:db/migration")
                .target("41").load().migrate();
        Database database = logicalRestore ? restore(migrated) : migrated;
        capture(database);
        String approved = fingerprint(database);
        switch (change) {
            case "REORDER" -> {
                database.jdbc().execute("UPDATE flyway_schema_history SET installed_rank=-1 WHERE version='27'");
                database.jdbc().execute("UPDATE flyway_schema_history SET installed_rank=27 WHERE version='28'");
                database.jdbc().execute("UPDATE flyway_schema_history SET installed_rank=28 WHERE version='27'");
                assertThat(database.jdbc().queryForObject(
                        "SELECT version FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 1", String.class)).isEqualTo("41");
            }
            case "V41_NOT_LATEST" -> database.jdbc().execute("UPDATE flyway_schema_history SET installed_rank=0 WHERE version='41'");
            case "OLDER_TAIL" -> database.jdbc().execute("UPDATE flyway_schema_history SET installed_rank=42 WHERE version='26'");
            default -> throw new AssertionError(change);
        }
        assertThat(fingerprint(database)).as("the historical catalog deliberately excludes physical ranks").isEqualTo(approved);
        String before = physical(database);
        assertThatThrownBy(() -> capture(database)).as(change)
                .isInstanceOfSatisfying(RecoverySnapshotReader.Rejected.class,
                        failure -> assertThat(failure.code()).isEqualTo(RecoverySnapshotReader.Rejected.Code.UNAVAILABLE))
                .hasNoCause();
        assertThat(physical(database)).isEqualTo(before);
    }

    @ParameterizedTest(name = "V41 read-only preflight locale={0}, restored={1}")
    @CsvSource({"C,false", "C,true", "en_US.utf8,false", "en_US.utf8,true"})
    void v41PreflightIsReadOnlyAndAcceptsNonContiguousLogicalRanks(String locale, boolean logicalRestore) throws Exception {
        Database migrated = freshDatabase(locale, locale);
        Flyway.configure().dataSource(migrated.jdbc().getDataSource()).locations("classpath:db/migration")
                .target("41").load().migrate();
        Database database = logicalRestore ? restore(migrated) : migrated;
        String approved = fingerprint(database);
        database.jdbc().execute("UPDATE flyway_schema_history SET installed_rank=installed_rank*10+1000");
        assertThat(fingerprint(database)).isEqualTo(approved);
        var statements = new ArrayList<String>();
        var observing = new JdbcTemplate(database.jdbc().getDataSource()) {
            @Override public <T> T queryForObject(String sql, Class<T> type) {
                statements.add(sql);
                return super.queryForObject(sql, type);
            }
        };
        String before = physical(database);
        readSchema(database, ignored -> {
            assertThat(RecoveryReadSchemaPreflight.checkpointVersion(observing)).isEqualTo(2);
            return "";
        });
        assertThat(statements).as("session accreditation, whole catalog, bounded V41 history").hasSize(3);
        assertThat(statements).allSatisfy(sql -> assertThat(sql)
                .doesNotContainPattern("(?i)\\b(?:INSERT|UPDATE|DELETE|TRUNCATE|ALTER|CREATE|DROP|GRANT|REVOKE)\\b"));
        assertThat(statements.stream().filter(sql -> sql.contains("WITH v41_history")).toList())
                .singleElement().asString().contains("LIMIT 16");
        assertThat(physical(database)).isEqualTo(before);
        assertThat(capture(database).formatVersion()).isEqualTo(2);
    }

    @Test void v41HistoryReadFailureRemainsSanitized() throws Exception {
        Flyway.configure().dataSource(source.jdbc().getDataSource()).locations("classpath:db/migration")
                .target("41").load().migrate();
        capture(source);
        var failing = new JdbcTemplate(source.jdbc().getDataSource()) {
            @Override public <T> T queryForObject(String sql, Class<T> type) {
                if (sql.contains("WITH v41_history"))
                    throw new org.springframework.dao.DataAccessResourceFailureException("synthetic-private-history-query-failure");
                return super.queryForObject(sql, type);
            }
        };
        assertThatThrownBy(() -> new RecoverySnapshotReader(failing, source.manager()).capture(environment, UUID.randomUUID()))
                .isInstanceOfSatisfying(RecoverySnapshotReader.Rejected.class,
                        failure -> assertThat(failure.code()).isEqualTo(RecoverySnapshotReader.Rejected.Code.UNAVAILABLE))
                .hasNoCause().hasMessageNotContaining("synthetic-private-history-query-failure");
    }

    @Test void v41CaptureNeverGrantsEventPrivilegesToRestrictedReaders() throws Exception {
        Flyway.configure().dataSource(source.jdbc().getDataSource()).locations("classpath:db/migration")
                .target("41").load().migrate();
        capture(source);
        String role = "v41_recovery_reader_" + UUID.randomUUID().toString().replace("-", "");
        source.jdbc().execute("CREATE ROLE " + role + " LOGIN PASSWORD 'synthetic-recovery-reader' "
                + "NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS");
        var dataSource = new DriverManagerDataSource(((DriverManagerDataSource) source.jdbc().getDataSource()).getUrl(),
                role, "synthetic-recovery-reader");
        Database restricted = new Database(source.name(), new JdbcTemplate(dataSource), new DataSourceTransactionManager(dataSource));
        for (String privilege : List.of("SELECT", "INSERT", "UPDATE", "DELETE", "TRUNCATE", "REFERENCES", "TRIGGER")) {
            assertThat(restricted.jdbc().queryForObject(
                    "SELECT has_table_privilege(current_user,'public.reparacion_email_eventos',?)", Boolean.class, privilege)).isFalse();
        }
        assertThatThrownBy(() -> new RecoverySnapshotReader(restricted.jdbc(), restricted.manager())
                .capture(environment, UUID.randomUUID())).isInstanceOf(RecoverySnapshotReader.Rejected.class).hasNoCause();
        for (String privilege : List.of("SELECT", "INSERT", "UPDATE", "DELETE", "TRUNCATE", "REFERENCES", "TRIGGER")) {
            assertThat(restricted.jdbc().queryForObject(
                    "SELECT has_table_privilege(current_user,'public.reparacion_email_eventos',?)", Boolean.class, privilege)).isFalse();
        }
    }

    @ParameterizedTest(name = "V42 recovery collate={0}, ctype={1}")
    @CsvSource({"C,C,true", "en_US.utf8,en_US.utf8,true", "C,en_US.utf8,false"})
    void deliveryMetadataPreservesRecoveryAfterLogicalRestore(String collate, String ctype, boolean accredited) throws Exception {
        Database migrated = freshDatabase(collate, ctype);
        Flyway.configure().dataSource(migrated.jdbc().getDataSource()).locations("classpath:db/migration").target("42").load().migrate();
        Database restored = restore(migrated);
        recordV42Profile(migrated, collate + "_" + ctype + "_MIGRATED");
        recordV42Profile(restored, collate + "_" + ctype + "_RESTORED");
        if (!accredited) {
            for (Database database : List.of(migrated, restored))
                assertThatThrownBy(() -> capture(database)).isInstanceOf(RecoverySnapshotReader.Rejected.class).hasNoCause();
        } else {
            assertThatCode(() -> capture(migrated)).as("legitimate V42 migrated recovery").doesNotThrowAnyException();
            assertThatCode(() -> capture(restored)).as("legitimate V42 restored recovery").doesNotThrowAnyException();
            assertThat(compare(capture(migrated), capture(restored)).status()).isEqualTo(Status.MATCH);
            assertThat(capture(migrated).formatVersion()).isEqualTo(2);
        }
    }

    @ParameterizedTest(name = "V42 strict recovery locale={0}, restored={1}")
    @CsvSource({"C,false", "C,true", "en_US.utf8,false", "en_US.utf8,true"})
    void v42RecoveryRejectsCatalogAclAndHistoryDrift(String locale, boolean logicalRestore) throws Exception {
        Database migrated = freshDatabase(locale, locale);
        Flyway.configure().dataSource(migrated.jdbc().getDataSource()).locations("classpath:db/migration")
                .target("42").load().migrate();
        Database baseline = logicalRestore ? restore(migrated) : migrated;
        capture(baseline);
        String approved = fingerprint(baseline);
        for (String change : List.of("COLUMN", "COLUMN_ACL", "OWNER", "ACL", "CHECK", "FOREIGN_KEY",
                "REPAIR_KEY", "EVENT_KEY", "INDEX", "LEASE_CHECK", "ACCEPT_CHECK", "ATTEMPT_CHECK", "PENDING_INDEX", "EXPIRY_INDEX", "RI_TRIGGER", "TRIGGER", "RLS", "RULE", "UNEXPECTED_RELATION",
                "LEGACY_CHECK", "HISTORY_MISSING", "HISTORY_CHECKSUM", "HISTORY_SCRIPT", "HISTORY_FAILED",
                "HISTORY_FUTURE", "HISTORY_DUPLICATE")) {
            Database corrupted = cloneDatabase(baseline);
            List<String> statements = switch (change) {
                case "COLUMN" -> List.of("ALTER TABLE reparacion_email_eventos ALTER COLUMN evento TYPE varchar(21)");
                case "COLUMN_ACL" -> List.of("GRANT SELECT (estado) ON reparacion_email_eventos TO PUBLIC");
                case "OWNER" -> List.of("ALTER TABLE reparacion_email_eventos OWNER TO pg_database_owner");
                case "ACL" -> List.of("GRANT SELECT ON reparacion_email_eventos TO PUBLIC");
                case "CHECK" -> List.of("ALTER TABLE reparacion_email_eventos DROP CONSTRAINT ck_reparacion_email_estado");
                case "FOREIGN_KEY" -> List.of("ALTER TABLE reparacion_email_eventos DROP CONSTRAINT fk_reparacion_email_pertenencia");
                case "REPAIR_KEY" -> List.of("ALTER TABLE reparaciones DROP CONSTRAINT uq_reparaciones_id_taller CASCADE");
                case "EVENT_KEY" -> List.of("ALTER TABLE reparacion_email_eventos DROP CONSTRAINT uq_reparacion_email_evento");
                case "LEASE_CHECK" -> List.of("ALTER TABLE reparacion_email_eventos DROP CONSTRAINT ck_reparacion_email_lease");
                case "ACCEPT_CHECK" -> List.of("ALTER TABLE reparacion_email_eventos DROP CONSTRAINT ck_reparacion_email_acceptance");
                case "ATTEMPT_CHECK" -> List.of("ALTER TABLE reparacion_email_eventos DROP CONSTRAINT ck_reparacion_email_attempt_count");
                case "PENDING_INDEX" -> List.of("DROP INDEX idx_reparacion_email_pending");
                case "EXPIRY_INDEX" -> List.of("DROP INDEX idx_reparacion_email_lease_expiry");
                case "INDEX" -> List.of("CREATE INDEX unexpected_recovery_event_index ON reparacion_email_eventos (estado)");
                case "RI_TRIGGER" -> List.of("ALTER TABLE reparacion_email_eventos DISABLE TRIGGER ALL");
                case "TRIGGER" -> List.of("CREATE TRIGGER unexpected_event_trigger BEFORE INSERT ON reparacion_email_eventos FOR EACH ROW EXECUTE FUNCTION public.cuenta_borrado_contexto_vacio_v37()");
                case "RLS" -> List.of("ALTER TABLE reparacion_email_eventos ENABLE ROW LEVEL SECURITY");
                case "RULE" -> List.of("CREATE RULE unexpected_recovery_event_rule AS ON DELETE TO reparacion_email_eventos DO ALSO SELECT 1");
                case "UNEXPECTED_RELATION" -> List.of("CREATE TABLE unexpected_recovery_relation (id bigint)");
                case "LEGACY_CHECK" -> List.of("ALTER TABLE equipos DROP CONSTRAINT ck_equipos_tipo");
                case "HISTORY_MISSING" -> List.of("DELETE FROM flyway_schema_history WHERE version='42'");
                case "HISTORY_CHECKSUM" -> List.of("UPDATE flyway_schema_history SET checksum=checksum+1 WHERE version='42'");
                case "HISTORY_SCRIPT" -> List.of("UPDATE flyway_schema_history SET script='V42__synthetic_drift.sql' WHERE version='42'");
                case "HISTORY_FAILED" -> List.of("UPDATE flyway_schema_history SET success=false WHERE version='42'");
                case "HISTORY_FUTURE" -> List.of("UPDATE flyway_schema_history SET version='43' WHERE version='42'");
                case "HISTORY_DUPLICATE" -> List.of("""
                        INSERT INTO flyway_schema_history(installed_rank,version,description,type,script,checksum,
                          installed_by,installed_on,execution_time,success)
                        SELECT 43,version,description,type,script,checksum,installed_by,installed_on,execution_time,success
                        FROM flyway_schema_history WHERE version='42'
                        """);
                default -> throw new AssertionError(change);
            };
            statements.forEach(corrupted.jdbc()::execute);
            assertThat(fingerprint(corrupted)).as(change).isNotEqualTo(approved);
            String before = physical(corrupted);
            assertThatThrownBy(() -> capture(corrupted)).as(change)
                    .isInstanceOfSatisfying(RecoverySnapshotReader.Rejected.class,
                            failure -> assertThat(failure.code()).isEqualTo(RecoverySnapshotReader.Rejected.Code.UNAVAILABLE))
                    .hasNoCause();
            assertThat(physical(corrupted)).as("rejected capture is read-only: " + change).isEqualTo(before);
        }
    }

    @ParameterizedTest(name = "V42 ordered recovery locale={0}, restored={1}, drift={2}")
    @CsvSource({"C,false,REORDER", "C,true,REORDER", "en_US.utf8,false,REORDER", "en_US.utf8,true,REORDER",
            "C,false,V42_NOT_LATEST", "C,true,V42_NOT_LATEST", "en_US.utf8,false,V42_NOT_LATEST", "en_US.utf8,true,V42_NOT_LATEST",
            "C,false,OLDER_TAIL", "C,true,OLDER_TAIL", "en_US.utf8,false,OLDER_TAIL", "en_US.utf8,true,OLDER_TAIL"})
    void v42RecoveryRejectsRankOnlyHistoryDrift(String locale, boolean logicalRestore, String change) throws Exception {
        Database migrated = freshDatabase(locale, locale);
        Flyway.configure().dataSource(migrated.jdbc().getDataSource()).locations("classpath:db/migration").target("42").load().migrate();
        Database database = logicalRestore ? restore(migrated) : migrated;
        capture(database);
        String approved = fingerprint(database);
        switch (change) {
            case "REORDER" -> {
                database.jdbc().execute("UPDATE flyway_schema_history SET installed_rank=-1 WHERE version='27'");
                database.jdbc().execute("UPDATE flyway_schema_history SET installed_rank=27 WHERE version='28'");
                database.jdbc().execute("UPDATE flyway_schema_history SET installed_rank=28 WHERE version='27'");
            }
            case "V42_NOT_LATEST" -> database.jdbc().execute("UPDATE flyway_schema_history SET installed_rank=0 WHERE version='42'");
            case "OLDER_TAIL" -> database.jdbc().execute("UPDATE flyway_schema_history SET installed_rank=43 WHERE version='26'");
            default -> throw new AssertionError(change);
        }
        assertThat(fingerprint(database)).as("whole catalog hash does not bind physical ranks").isEqualTo(approved);
        String before = physical(database);
        assertThatThrownBy(() -> capture(database)).isInstanceOf(RecoverySnapshotReader.Rejected.class).hasNoCause();
        assertThat(physical(database)).isEqualTo(before);
    }

    @ParameterizedTest(name = "V43 paid metadata recovery collate={0}, ctype={1}")
    @CsvSource({"C,C,true", "en_US.utf8,en_US.utf8,true", "C,en_US.utf8,false"})
    void paidMetadataPreservesRecoveryAfterRepeatedLogicalRestore(String collate, String ctype, boolean accredited) throws Exception {
        Database migrated = freshDatabase(collate, ctype);
        Flyway.configure().dataSource(migrated.jdbc().getDataSource()).locations("classpath:db/migration").target("43").load().migrate();
        long workshop = migrated.jdbc().queryForObject("INSERT INTO talleres(nombre) VALUES('Synthetic paid recovery') RETURNING id", Long.class);
        long subscription = migrated.jdbc().queryForObject("INSERT INTO suscripciones(taller_id,plan,estado) VALUES(?,'PRO','ACTIVA') RETURNING id", Long.class, workshop);
        long link = migrated.jdbc().queryForObject("""
                INSERT INTO subscription_provider_links(suscripcion_id,provider,external_subscription_id,
                  external_reference,idempotency_key,status,is_current,created_at,updated_at,cancellation_confirmed_at)
                VALUES(?,'MERCADOPAGO','synthetic-paid-recovery','synthetic-paid-ref','synthetic-paid-key',
                  'cancelled',true,now(),now(),TIMESTAMPTZ '2026-01-31 00:00:00Z') RETURNING id
                """, Long.class, subscription);
        migrated.jdbc().update("UPDATE suscripciones SET pro_paid_provider_link_id=?,pro_paid_through=TIMESTAMPTZ '2026-02-28 00:00:00Z' WHERE id=?", link, subscription);
        migrated.jdbc().update("""
                INSERT INTO subscription_payments(suscripcion_id,provider,external_authorized_payment_id,
                  external_payment_id,amount,currency,created_at,updated_at,provider_link_id,approved_at)
                VALUES(?,'MERCADOPAGO','synthetic-paid-invoice','synthetic-paid-actual',10000,'ARS',now(),now(),?,TIMESTAMPTZ '2026-01-31 00:00:00Z')
                """, subscription, link);
        Database restored = restore(migrated), twice = restore(restored);
        for (Database database : List.of(restored, twice)) {
            assertThat(database.jdbc().queryForObject("""
                    SELECT s.pro_paid_through=TIMESTAMPTZ '2026-02-28 00:00:00Z' AND s.pro_paid_provider_link_id=l.id
                      AND l.cancellation_confirmed_at=TIMESTAMPTZ '2026-01-31 00:00:00Z'
                      AND p.provider_link_id=l.id AND p.approved_at=TIMESTAMPTZ '2026-01-31 00:00:00Z'
                    FROM suscripciones s JOIN subscription_provider_links l ON l.suscripcion_id=s.id
                      JOIN subscription_payments p ON p.suscripcion_id=s.id WHERE s.id=?
                    """, Boolean.class, subscription)).isTrue();
        }
        if (!accredited) {
            for (Database database : List.of(migrated, restored, twice))
                assertThatThrownBy(() -> capture(database)).isInstanceOf(RecoverySnapshotReader.Rejected.class).hasNoCause();
        } else {
            assertThat(compare(capture(migrated), capture(restored)).status()).isEqualTo(Status.MATCH);
            assertThat(compare(capture(migrated), capture(twice)).status()).isEqualTo(Status.MATCH);
            assertThat(capture(migrated).formatVersion()).isEqualTo(2);
            assertThat(fingerprint(twice)).isEqualTo(fingerprint(restored));
        }
    }

    @ParameterizedTest(name = "V43 strict paid recovery locale={0}, restored={1}, catalog version={2}")
    @CsvSource(value = {"C,false,NATIVE", "C,true,NATIVE", "en_US.utf8,false,NULL", "en_US.utf8,true,NULL",
            "en_US.utf8,false,2.41", "en_US.utf8,true,2.41"})
    void v43RecoveryRejectsPaidMetadataAndHistoryDriftWithoutWrites(
            String locale, boolean logicalRestore, String catalogVersion) throws Exception {
        Database migrated = freshDatabase(locale, locale);
        Flyway.configure().dataSource(migrated.jdbc().getDataSource()).locations("classpath:db/migration").target("43").load().migrate();
        Database baseline = logicalRestore ? restore(migrated) : migrated;
        String nativeVersion = collationVersion(baseline);
        applySyntheticV43CatalogVersion(baseline, catalogVersion);
        capture(baseline);
        String approved = fingerprint(baseline);
        assertThat(approved).isEqualTo(expectedV43Fingerprint(baseline, logicalRestore));
        restoreNativeCollationVersion(baseline, nativeVersion);
        for (String mutation : List.of(
                "ALTER TABLE suscripciones ALTER COLUMN pro_paid_through TYPE timestamp without time zone",
                "ALTER TABLE subscription_payments ALTER COLUMN approved_at SET DEFAULT CURRENT_TIMESTAMP",
                "ALTER TABLE subscription_provider_links DROP COLUMN cancellation_confirmed_at",
                "ALTER TABLE suscripciones DROP CONSTRAINT ck_suscripcion_paid_metadata_v43",
                "ALTER TABLE suscripciones DROP CONSTRAINT fk_suscripcion_paid_provider_link_v43",
                "ALTER TABLE subscription_payments DROP CONSTRAINT fk_subscription_payment_provider_binding_v43",
                "DROP INDEX uq_subscription_payment_actual_evidence_v43",
                "ALTER TABLE subscription_payments DISABLE TRIGGER zz_subscription_payment_paid_anchor_v43",
                "GRANT SELECT(pro_paid_through) ON suscripciones TO PUBLIC",
                "GRANT EXECUTE ON FUNCTION public.subscription_payment_paid_anchor_guard_v43() TO PUBLIC",
                "ALTER TABLE equipos DROP CONSTRAINT ck_equipos_tipo",
                "ALTER TABLE cobros DROP CONSTRAINT uq_cobros_taller_reparacion_operacion",
                "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT ck_reparacion_email_lease",
                "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT ck_reparacion_email_acceptance",
                "DELETE FROM flyway_schema_history WHERE version='43'",
                "UPDATE flyway_schema_history SET checksum=checksum+1 WHERE version='43'",
                "UPDATE flyway_schema_history SET script='V43__synthetic_drift.sql' WHERE version='43'",
                "UPDATE flyway_schema_history SET success=false WHERE version='43'",
                "UPDATE flyway_schema_history SET version='44' WHERE version='43'",
                "INSERT INTO flyway_schema_history(installed_rank,version,description,type,script,checksum,installed_by,installed_on,execution_time,success) SELECT 44,version,description,type,script,checksum,installed_by,installed_on,execution_time,success FROM flyway_schema_history WHERE version='43'")) {
            Database corrupted = cloneDatabase(baseline);
            applySyntheticV43CatalogVersion(corrupted, catalogVersion);
            assertThat(fingerprint(corrupted)).as("clone starts at the accredited profile").isEqualTo(approved);
            corrupted.jdbc().execute(mutation);
            assertThat(fingerprint(corrupted)).as(mutation).isNotEqualTo(approved);
            String before = physical(corrupted);
            assertThatThrownBy(() -> capture(corrupted)).isInstanceOf(RecoverySnapshotReader.Rejected.class).hasNoCause();
            assertThat(physical(corrupted)).as("rejected paid recovery remains read-only").isEqualTo(before);
        }
    }

    @ParameterizedTest(name = "V43 ordered/read-only recovery locale={0}, restored={1}, catalog version={2}")
    @CsvSource(value = {"C,false,NATIVE", "C,true,NATIVE", "en_US.utf8,false,NULL", "en_US.utf8,true,NULL",
            "en_US.utf8,false,2.41", "en_US.utf8,true,2.41"})
    void v43RecoveryRequiresExactOrderedLatestHistoryAndKeepsBoundedReadOnlyPreflight(
            String locale, boolean logicalRestore, String catalogVersion) throws Exception {
        Database migrated = freshDatabase(locale, locale);
        Flyway.configure().dataSource(migrated.jdbc().getDataSource()).locations("classpath:db/migration").target("43").load().migrate();
        Database baseline = logicalRestore ? restore(migrated) : migrated;
        String nativeVersion = collationVersion(baseline);
        applySyntheticV43CatalogVersion(baseline, catalogVersion);
        String approved = fingerprint(baseline);
        assertThat(approved).isEqualTo(expectedV43Fingerprint(baseline, logicalRestore));
        restoreNativeCollationVersion(baseline, nativeVersion);
        for (String change : List.of("REORDER", "NOT_LATEST", "OLDER_TAIL")) {
            Database database = cloneDatabase(baseline);
            applySyntheticV43CatalogVersion(database, catalogVersion);
            assertThat(fingerprint(database)).as("clone starts at the accredited profile").isEqualTo(approved);
            switch (change) {
                case "REORDER" -> {
                    database.jdbc().execute("UPDATE flyway_schema_history SET installed_rank=-1 WHERE version='27'");
                    database.jdbc().execute("UPDATE flyway_schema_history SET installed_rank=27 WHERE version='28'");
                    database.jdbc().execute("UPDATE flyway_schema_history SET installed_rank=28 WHERE version='27'");
                }
                case "NOT_LATEST" -> database.jdbc().execute("UPDATE flyway_schema_history SET installed_rank=0 WHERE version='43'");
                case "OLDER_TAIL" -> database.jdbc().execute("UPDATE flyway_schema_history SET installed_rank=44 WHERE version='26'");
                default -> throw new AssertionError(change);
            }
            assertThat(fingerprint(database)).as("catalog deliberately excludes physical ranks").isEqualTo(approved);
            String before = physical(database);
            assertThatThrownBy(() -> capture(database)).isInstanceOf(RecoverySnapshotReader.Rejected.class).hasNoCause();
            assertThat(physical(database)).isEqualTo(before);
        }
        baseline.jdbc().execute("UPDATE flyway_schema_history SET installed_rank=installed_rank*10+1000");
        var statements = new ArrayList<String>();
        var observing = new JdbcTemplate(baseline.jdbc().getDataSource()) {
            @Override public <T> T queryForObject(String sql, Class<T> type) {
                statements.add(sql); return super.queryForObject(sql, type);
            }
        };
        String before = physical(baseline);
        readSchema(baseline, ignored -> {
            assertThat(RecoveryReadSchemaPreflight.checkpointVersion(observing)).isEqualTo(2); return "";
        });
        assertThat(statements).hasSize(3).allSatisfy(sql -> assertThat(sql)
                .doesNotContainPattern("(?i)\\b(?:INSERT|UPDATE|DELETE|TRUNCATE|ALTER|CREATE|DROP|GRANT|REVOKE)\\b"));
        assertThat(statements.stream().filter(sql -> sql.contains("WITH v43_history")).toList())
                .singleElement().asString().contains("LIMIT 18");
        assertThat(physical(baseline)).isEqualTo(before);
        assertThat(capture(baseline).formatVersion()).isEqualTo(2);
        var failing = new JdbcTemplate(baseline.jdbc().getDataSource()) {
            @Override public <T> T queryForObject(String sql, Class<T> type) {
                if (sql.contains("WITH v43_history")) throw new org.springframework.dao.DataAccessResourceFailureException("synthetic-private-v43-query");
                return super.queryForObject(sql, type);
            }
        };
        assertThatThrownBy(() -> new RecoverySnapshotReader(failing, baseline.manager()).capture(environment, UUID.randomUUID()))
                .isInstanceOf(RecoverySnapshotReader.Rejected.class).hasNoCause().hasMessageNotContaining("synthetic-private-v43-query");
    }

    @ParameterizedTest(name = "V43 rejects unknown database collation version, restored={0}")
    @ValueSource(booleans = {false, true})
    void v43RecoveryRejectsUnknownCollationVersionWithoutWrites(boolean logicalRestore) throws Exception {
        Database migrated = freshDatabase("en_US.utf8", "en_US.utf8");
        Flyway.configure().dataSource(migrated.jdbc().getDataSource()).locations("classpath:db/migration")
                .target("43").load().migrate();
        Database database = logicalRestore ? restore(migrated) : migrated;
        String approved = fingerprint(database);
        assertThat(approved).isEqualTo(expectedV43Fingerprint(database, logicalRestore));
        assertThat(capture(database).formatVersion()).isEqualTo(2);
        database.jdbc().update("UPDATE pg_catalog.pg_database SET datcollversion=? WHERE datname=current_database()",
                "synthetic-unaccredited-version");
        String rejected = fingerprint(database), before = physical(database);
        assertThat(rejected).isNotEqualTo(approved);
        assertThatThrownBy(() -> capture(database)).isInstanceOf(RecoverySnapshotReader.Rejected.class).hasNoCause();
        assertThat(fingerprint(database)).isEqualTo(rejected);
        assertThat(physical(database)).isEqualTo(before);
    }

    @ParameterizedTest(name = "genuine V44 stays unsupported for recovery, restored={0}")
    @ValueSource(booleans = {false, true})
    void v44MigrationRemainsUnaccreditedForRecoveryWithoutWrites(boolean logicalRestore) throws Exception {
        Database migrated = freshDatabase();
        Flyway.configure().dataSource(migrated.jdbc().getDataSource()).locations("classpath:db/migration")
                .target("44").load().migrate();
        Database database = logicalRestore ? restore(migrated) : migrated;
        assertThat(database.jdbc().queryForObject(
                "SELECT version FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 1", String.class))
                .isEqualTo("44");
        String schema = fingerprint(database), before = physical(database);
        assertThatThrownBy(() -> capture(database)).isInstanceOf(RecoverySnapshotReader.Rejected.class)
                .hasNoCause().hasMessage("No se pudo capturar el checkpoint de recuperación.");
        assertThat(fingerprint(database)).isEqualTo(schema);
        assertThat(physical(database)).isEqualTo(before);
    }

    private static String expectedV43Fingerprint(Database database, boolean logicalRestore) {
        String locale = database.jdbc().queryForObject(
                "SELECT datcollate FROM pg_database WHERE datname=current_database()", String.class);
        String version = database.jdbc().queryForObject(
                "SELECT datcollversion FROM pg_database WHERE datname=current_database()", String.class);
        if ("C".equals(locale)) {
            assertThat(version).isNull();
            return logicalRestore ? RecoveryReadSchemaPreflight.RESTORED_V43_C : RecoveryReadSchemaPreflight.MIGRATED_V43_C;
        }
        assertThat(locale).isEqualTo("en_US.utf8");
        return switch (version) {
            case null -> logicalRestore ? RecoveryReadSchemaPreflight.RESTORED_V43_EN_US_NULL_COLLATION_VERSION
                    : RecoveryReadSchemaPreflight.MIGRATED_V43_EN_US_NULL_COLLATION_VERSION;
            case "2.41" -> logicalRestore ? RecoveryReadSchemaPreflight.RESTORED_V43 : RecoveryReadSchemaPreflight.MIGRATED_V43;
            default -> throw new AssertionError("Unaccredited fixture collation version: " + version);
        };
    }

    /** Synthetic catalog-profile validation only; this does not certify another OS or libc runtime. */
    private static void applySyntheticV43CatalogVersion(Database database, String version) {
        if ("NATIVE".equals(version)) return;
        assertThat(version).isIn("NULL", "2.41");
        assertThat(database.jdbc().update(
                "UPDATE pg_catalog.pg_database SET datcollversion=? WHERE datname=current_database()",
                "NULL".equals(version) ? null : version)).isOne();
    }

    private static String collationVersion(Database database) {
        return database.jdbc().queryForObject(
                "SELECT datcollversion FROM pg_database WHERE datname=current_database()", String.class);
    }

    /**
     * Restores the runtime's own collation version before the database is used as a createdb template:
     * PostgreSQL refuses to copy a template whose synthetic version it cannot determine on this runtime.
     * Each clone re-applies the synthetic profile and asserts it still starts at the accredited fingerprint.
     */
    private static void restoreNativeCollationVersion(Database database, String nativeVersion) {
        assertThat(database.jdbc().update(
                "UPDATE pg_catalog.pg_database SET datcollversion=? WHERE datname=current_database()",
                nativeVersion)).isOne();
        assertThat(collationVersion(database)).isEqualTo(nativeVersion);
    }

    /** Independent raw whole-public catalog evidence; optional artifact output is confined to the local proof. */
    private static void recordV41Profile(Database database, String profile) throws Exception {
        var sqlField = RecoveryReadSchemaPreflight.class.getDeclaredField("SQL");
        sqlField.setAccessible(true);
        String sql = (String) sqlField.get(null);
        String catalog = readSchema(database, jdbc -> jdbc.queryForObject(sql, String.class));
        String measured = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(("ordenfix-recovery-read-schema/2\n" + catalog).getBytes(StandardCharsets.UTF_8)));
        assertThat(fingerprint(database)).isEqualTo(measured);
        System.out.println("RECOVERY_V41_" + profile + "=" + measured);
        String output = System.getProperty("ordenfix.recovery.measurement-dir");
        if (output != null) {
            Path directory = Path.of(output).resolve(profile);
            Files.createDirectories(directory);
            Files.writeString(directory.resolve("catalog.sql"), sql);
            Files.writeString(directory.resolve("catalog.json"), catalog);
            Files.writeString(directory.resolve("fingerprint.txt"), measured + "\n");
            Files.writeString(directory.resolve("metadata.json"), database.jdbc().queryForObject("""
                    SELECT jsonb_build_object('server_version',version(),'server_version_num',current_setting('server_version_num'),
                      'datcollate',datcollate,'datctype',datctype,'datlocprovider',datlocprovider,
                      'datcollversion',datcollversion,'history',
                      (SELECT jsonb_agg(to_jsonb(h) ORDER BY installed_rank) FROM public.flyway_schema_history h))::text
                    FROM pg_database WHERE datname=current_database()
                    """, String.class));
        }
    }

    private static void recordV42Profile(Database database, String profile) throws Exception {
        var sqlField = RecoveryReadSchemaPreflight.class.getDeclaredField("SQL");
        sqlField.setAccessible(true);
        String sql = (String) sqlField.get(null);
        String catalog = readSchema(database, jdbc -> jdbc.queryForObject(sql, String.class));
        String measured = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(("ordenfix-recovery-read-schema/2\n" + catalog).getBytes(StandardCharsets.UTF_8)));
        assertThat(fingerprint(database)).isEqualTo(measured);
        System.out.println("RECOVERY_V42_" + profile + "=" + measured);
        String output = System.getProperty("ordenfix.recovery.measurement-dir");
        if (output != null) {
            Path directory = Path.of(output).resolve(profile);
            Files.createDirectories(directory);
            Files.writeString(directory.resolve("catalog.sql"), sql);
            Files.writeString(directory.resolve("catalog.json"), catalog);
            Files.writeString(directory.resolve("fingerprint.txt"), measured + "\n");
            Files.writeString(directory.resolve("metadata.json"), database.jdbc().queryForObject("""
                    SELECT jsonb_build_object('server_version',version(),'server_version_num',current_setting('server_version_num'),
                      'datcollate',datcollate,'datctype',datctype,'datlocprovider',datlocprovider,
                      'datcollversion',datcollversion,'history',
                      (SELECT jsonb_agg(to_jsonb(h) ORDER BY installed_rank) FROM public.flyway_schema_history h))::text
                    FROM pg_database WHERE datname=current_database()
                    """, String.class));
        }
    }

    private static Database cloneDatabase(Database original) throws Exception {
        String name = "profile_" + UUID.randomUUID().toString().replace("-", "");
        command("createdb", "--host=/var/run/postgresql", "--username=fixture", "--template=" + original.name(), name);
        var dataSource = new DriverManagerDataSource("jdbc:postgresql://" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/" + name, "fixture", "fixture-password");
        return new Database(name, new JdbcTemplate(dataSource), new DataSourceTransactionManager(dataSource));
    }

    @ParameterizedTest(name = "same-epoch recovery detects {0}")
    @ValueSource(strings = {"USERNAME", "EMAIL", "PASSWORD", "NAME", "CONTACT", "PAYMENT", "QR", "RECEIPT"})
    void restoredProfileDataCannotHideBehindUnchangedEpochsAndClosure(String field) throws Exception {
        Actor actor = actor();
        suppress(actor);
        Snapshot expected = capture(source);
        Database restored = restore(source);
        assertThat(compare(expected, capture(restored)).status()).isEqualTo(Status.MATCH);
        var epochs = restored.jdbc().queryForList("SELECT id,token_version FROM users ORDER BY id");
        String schema = fingerprint(restored);
        // Simulate a bad maintenance merge of old payloads after restore, as the database owner.
        // Trigger enforcement is restored before capture; production code never disables it.
        var mutation = new TransactionTemplate(restored.manager());
        mutation.executeWithoutResult(status -> {
            restored.jdbc().execute("SET LOCAL session_replication_role=replica");
            switch (field) {
                case "USERNAME" -> restored.jdbc().update("UPDATE users SET username='Synthetic original owner' WHERE id=?", actor.user());
                case "EMAIL" -> restored.jdbc().update("UPDATE users SET email='original-profile@synthetic.invalid' WHERE id=?", actor.user());
                case "PASSWORD" -> restored.jdbc().update("UPDATE users SET password='synthetic-old-credential' WHERE id=?", actor.user());
                case "NAME" -> restored.jdbc().update("UPDATE talleres SET nombre='Synthetic original workshop' WHERE id=?", actor.workshop());
                case "CONTACT" -> restored.jdbc().update("UPDATE talleres SET email_contacto='original-contact@synthetic.invalid',telefono='555-0100' WHERE id=?", actor.workshop());
                case "PAYMENT" -> restored.jdbc().update("UPDATE talleres SET alias_cobro='synthetic.alias',titular_cobro='Synthetic holder',entidad_cobro='Synthetic entity',mostrar_en_resumen=true WHERE id=?", actor.workshop());
                case "QR" -> restored.jdbc().update("INSERT INTO taller_qr_cobro(taller_id,png,sha256) VALUES(?,?,?)", actor.workshop(), new byte[]{1}, "a".repeat(64));
                case "RECEIPT" -> restored.jdbc().update("DELETE FROM cuenta_perfil_bajas WHERE taller_id=?", actor.workshop());
                default -> throw new AssertionError(field);
            }
        });
        assertThat(fingerprint(restored)).as("only rows changed, not the approved restored schema").isEqualTo(schema);
        assertThat(restored.jdbc().queryForList("SELECT id,token_version FROM users ORDER BY id")).isEqualTo(epochs);
        Snapshot actual = capture(restored);
        assertThat(actual.workshops().getFirst().surfaces().get(Surface.USERS))
                .isEqualTo(expected.workshops().getFirst().surfaces().get(Surface.USERS));
        assertThat(actual.workshops().getFirst().surfaces().get(Surface.WORKSHOP))
                .isEqualTo(expected.workshops().getFirst().surfaces().get(Surface.WORKSHOP));
        assertThat(compare(expected, actual).findings()).containsExactly(
                new Finding(actor.workshop(), Surface.PROFILE_DELETIONS, Issue.SURFACE_CHANGED));
    }

    @Test void legacySchemaProducesLegacyCoverageAndCannotMatchV38EvenWhenEmpty() throws Exception {
        Database legacy = freshDatabase();
        Flyway.configure().dataSource(legacy.jdbc().getDataSource()).locations("classpath:db/migration")
                .target("37").load().migrate();
        Snapshot previous = capture(legacy), current = capture(source);
        assertThat(previous.formatVersion()).isEqualTo(1);
        assertThat(current.formatVersion()).isEqualTo(2);
        assertThatThrownBy(() -> compare(previous, current)).isInstanceOf(IllegalArgumentException.class).hasNoCause();
    }

    @Test void profileReceiptTriggerDriftStillRejectsTheWholeCapture() {
        Actor actor = actor();
        suppress(actor);
        capture(source);
        source.jdbc().execute("ALTER TABLE cuenta_perfil_bajas DISABLE TRIGGER USER");
        String before = physical(source);
        assertThatThrownBy(() -> capture(source)).isInstanceOf(RecoverySnapshotReader.Rejected.class).hasNoCause();
        assertThat(physical(source)).isEqualTo(before);
    }

    private Snapshot capture(Database database) {
        String before = physical(database);
        var snapshot = new RecoverySnapshotReader(database.jdbc(), database.manager()).capture(environment, UUID.randomUUID());
        assertThat(physical(database)).as("capture is read-only").isEqualTo(before);
        return snapshot;
    }

    private static String physical(Database database) {
        var rows = new StringBuilder();
        for (String table : List.of("talleres", "users", "cuenta_cierres", "cuenta_perfil_bajas", "taller_qr_cobro", "reparaciones", "reparacion_email_eventos")) {
            if (!Boolean.TRUE.equals(database.jdbc().queryForObject("SELECT to_regclass(?) IS NOT NULL", Boolean.class, "public." + table))) continue;
            rows.append(database.jdbc().queryForObject("SELECT coalesce(jsonb_agg(r ORDER BY r::text),'[]'::jsonb)::text "
                    + "FROM (SELECT to_jsonb(t)||jsonb_build_object('row_version',t.xmin::text) AS r FROM public." + table + " t) v", String.class));
        }
        return rows.toString();
    }

    private Actor actor() {
        long workshop = source.jdbc().queryForObject("""
                INSERT INTO talleres(nombre,email_contacto,telefono,alias_cobro,titular_cobro,entidad_cobro,mostrar_en_resumen)
                VALUES('Synthetic original workshop','original-contact@synthetic.invalid','555-0100',
                       'synthetic.alias','Synthetic holder','Synthetic entity',true) RETURNING id
                """, Long.class);
        long user = source.jdbc().queryForObject("""
                INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version)
                VALUES('Synthetic original owner','original-profile@synthetic.invalid','synthetic-old-credential','ADMIN',?,true,true,0) RETURNING id
                """, Long.class, workshop);
        source.jdbc().update("""
                INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version)
                VALUES('Synthetic employee','employee-profile@synthetic.invalid','synthetic-employee-credential','USER',?,false,true,0)
                """, workshop);
        source.jdbc().update("INSERT INTO taller_qr_cobro(taller_id,png,sha256) VALUES(?,?,?)", workshop, new byte[]{1}, "a".repeat(64));
        UUID reference = UUID.randomUUID();
        var tx = new TransactionTemplate(source.manager());
        tx.executeWithoutResult(status -> {
            new WorkshopClosureGate(source.jdbc()).lockExclusive(workshop);
            OffsetDateTime confirmed = source.jdbc().queryForObject("SELECT clock_timestamp()-INTERVAL '8 days'", OffsetDateTime.class);
            source.jdbc().update("UPDATE users SET token_version=token_version+1 WHERE taller_id=?", workshop);
            source.jdbc().update("""
                    INSERT INTO cuenta_cierres(referencia,taller_id,titular_id,generacion,estado,politica,
                      confirmado_en,reversible_hasta,eliminacion_prevista_en)
                    VALUES(?,?,?,1,'RESTRINGIDO','ordenfix-cierre/1',?,?,?)
                    """, reference, workshop, user, confirmed, confirmed.plusDays(7), confirmed.plusDays(37));
            source.jdbc().update("""
                    UPDATE talleres SET cierre_estado='RESTRINGIDO',cierre_version=1,cierre_referencia=?,
                      cierre_confirmado_en=?,cierre_reversible_hasta=?,cierre_eliminacion_prevista_en=? WHERE id=?
                    """, reference, confirmed, confirmed.plusDays(7), confirmed.plusDays(37), workshop);
        });
        return new Actor(workshop, user, reference);
    }

    private void suppress(Actor actor) {
        var tx = new TransactionTemplate(source.manager());
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.executeWithoutResult(status -> {
            new WorkshopClosureGate(source.jdbc()).lockExclusive(actor.workshop());
            String result = source.jdbc().queryForObject("SELECT public.cuenta_cierre_suprimir_perfil_v38(?,?,?)->>'status'",
                    String.class, UUID.randomUUID(), actor.workshop(), actor.reference());
            assertThat(result).isEqualTo("SUPPRESSED");
        });
    }

    private static String fingerprint(Database database) {
        return readSchema(database, RecoveryReadSchemaPreflight::fingerprint);
    }

    private static String readSchema(Database database, java.util.function.Function<JdbcTemplate, String> read) {
        var tx = new TransactionTemplate(database.manager());
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        tx.setReadOnly(true);
        return tx.execute(status -> {
            var jdbc = database.jdbc();
            jdbc.execute("SET TRANSACTION READ ONLY");
            jdbc.execute("SET LOCAL row_security=off");
            jdbc.execute("SET LOCAL search_path=pg_catalog, public, pg_temp");
            jdbc.execute("SET LOCAL TIME ZONE 'UTC'");
            jdbc.execute("SET LOCAL DateStyle='ISO, YMD'");
            jdbc.execute("SET LOCAL IntervalStyle='postgres'");
            jdbc.execute("SET LOCAL bytea_output='hex'");
            jdbc.execute("SET LOCAL extra_float_digits=3");
            return read.apply(jdbc);
        });
    }

    private static Database freshDatabase() throws Exception {
        return freshDatabase("en_US.utf8", "en_US.utf8");
    }

    private static Database freshDatabase(String collate, String ctype) throws Exception {
        String name = "profile_" + UUID.randomUUID().toString().replace("-", "");
        command("createdb", "--host=/var/run/postgresql", "--username=fixture", "--template=template0",
                "--lc-collate=" + collate, "--lc-ctype=" + ctype, name);
        var dataSource = new DriverManagerDataSource("jdbc:postgresql://" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/" + name, "fixture", "fixture-password");
        return new Database(name, new JdbcTemplate(dataSource), new DataSourceTransactionManager(dataSource));
    }

    private static Database restore(Database original) throws Exception {
        String dump = "/tmp/" + UUID.randomUUID() + ".dump";
        command("pg_dump", "--host=/var/run/postgresql", "--username=fixture", "--dbname=" + original.name(),
                "--format=custom", "--file=" + dump);
        var locale = original.jdbc().queryForMap(
                "SELECT datcollate,datctype FROM pg_database WHERE datname=current_database()");
        Database restored = freshDatabase((String) locale.get("datcollate"), (String) locale.get("datctype"));
        command("pg_restore", "--host=/var/run/postgresql", "--username=fixture", "--dbname=" + restored.name(),
                "--exit-on-error", "--single-transaction", "--no-owner", dump);
        return restored;
    }

    private static void command(String... args) throws Exception {
        var result = POSTGRES.execInContainer(args);
        assertThat(result.getExitCode()).as("synthetic PostgreSQL maintenance: %s", result.getStderr()).isZero();
    }

    private record Actor(long workshop, long user, UUID reference) { }
    private record Database(String name, JdbcTemplate jdbc, DataSourceTransactionManager manager) { }
}
