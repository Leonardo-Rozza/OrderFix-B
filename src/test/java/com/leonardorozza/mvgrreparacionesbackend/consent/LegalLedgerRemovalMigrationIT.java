package com.leonardorozza.mvgrreparacionesbackend.consent;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V47 removes the V27-V30 legal ledger: fail-closed on evidence, no leftovers, living guards intact (synthetic data). */
@Testcontainers
class LegalLedgerRemovalMigrationIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE);

    private static final Set<String> KEPT_TABLES = Set.of("legal_document", "legal_acceptance");
    private static final Set<String> KEPT_SEQUENCES = Set.of("legal_document_id_seq", "legal_acceptance_id_seq");
    private static final Set<String> KEPT_FUNCTIONS = Set.of("legal_exigir_read_committed");
    private static final Set<String> KEPT_TRIGGERS = Set.of("trg_legal_document_append_only", "trg_legal_acceptance_append_only");
    private static final String CLOSURE_PREFIX = "ordenfix:closure:";

    private static JdbcTemplate admin;
    private static DataSource latestSource;
    private static JdbcTemplate latest;
    private static Set<String> droppedTables;
    private static Set<String> droppedFunctions;
    private static Set<String> droppedSequences;
    private static Set<String> droppedTriggers;
    private static Set<String> oldDataSnapshot;
    private static long workshop;
    private static long user;
    private static long repair;
    private static long consentDocument;

    @BeforeAll
    static void migrateAnOrdinaryDatabaseFrom46To47() {
        admin = new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        latestSource = database("v47_upgrade");
        migrate(latestSource, "46");
        latest = new JdbcTemplate(latestSource);

        droppedTables = names("SELECT relname FROM pg_class WHERE relnamespace='public'::regnamespace AND relkind IN ('r','p') AND relname LIKE 'legal\\_%'");
        droppedFunctions = names("SELECT proname FROM pg_proc WHERE pronamespace='public'::regnamespace AND proname LIKE 'legal\\_%'");
        droppedSequences = names("SELECT relname FROM pg_class WHERE relnamespace='public'::regnamespace AND relkind='S' AND relname LIKE 'legal\\_%'");
        droppedTriggers = names("SELECT DISTINCT tgname FROM pg_trigger WHERE NOT tgisinternal AND tgname LIKE '%legal%'");
        droppedTables.removeAll(KEPT_TABLES);
        droppedFunctions.removeAll(KEPT_FUNCTIONS);
        droppedSequences.removeAll(KEPT_SEQUENCES);
        droppedTriggers.removeAll(KEPT_TRIGGERS);

        workshop = latest.queryForObject("INSERT INTO talleres(nombre) VALUES('Ordinary workshop') RETURNING id", Long.class);
        user = newUser(latest, workshop, "ordinary");
        repair = newRepair(latest, workshop);
        consentDocument = latest.queryForObject("""
                INSERT INTO legal_document(tipo,version,titulo,contenido,sha256,publicado_en)
                VALUES('TERMINOS','1','T','synthetic',encode(sha256(convert_to('synthetic','UTF8')),'hex'),now()) RETURNING id
                """, Long.class);
        latest.update("INSERT INTO legal_acceptance(user_id,taller_id,document_id,aceptado_en,contexto) VALUES(?,?,?,now(),'REGISTRO')",
                user, workshop, consentDocument);
        oldDataSnapshot = ordinaryData(latest);

        migrate(latestSource, "47");
    }

    @Test
    void refusesToDropAnythingWhenEvidenceExistsAndKeepsTheDatabaseAtV46() throws Exception {
        DataSource source = database("v47_refuses");
        migrate(source, "46");
        var jdbc = new JdbcTemplate(source);
        long ownWorkshop = jdbc.queryForObject("INSERT INTO talleres(nombre) VALUES('Evidence') RETURNING id", Long.class);
        long owner = newUser(jdbc, ownWorkshop, "evidence");
        try (Connection connection = source.getConnection(); var statement = connection.createStatement()) {
            // Minimal historical row: guards are bypassed, constraints still apply.
            statement.execute("SET session_replication_role = replica");
            statement.execute("INSERT INTO legal_aceptacion_lotes(id,user_id,taller_id,rol_wire,audiencia,required_set_revision,aceptado_en,revision_scheme) VALUES ('"
                    + UUID.randomUUID() + "'," + owner + "," + ownWorkshop + ",'ADMIN','ADMIN_TITULAR','sha256:" + "a".repeat(64) + "',now(),'SCOPE_V1')");
        }
        Set<String> tablesBefore = names(jdbc, "SELECT relname FROM pg_class WHERE relnamespace='public'::regnamespace AND relkind='r' AND relname LIKE 'legal\\_%'");
        assertThat(tablesBefore).containsAll(droppedTables);

        assertThatThrownBy(() -> migrate(source, "47")).hasMessageContaining("V47 cancelada");

        assertThat(names(jdbc, "SELECT relname FROM pg_class WHERE relnamespace='public'::regnamespace AND relkind='r' AND relname LIKE 'legal\\_%'"))
                .isEqualTo(tablesBefore);
        assertThat(names(jdbc, "SELECT proname FROM pg_proc WHERE pronamespace='public'::regnamespace AND proname LIKE 'legal\\_%'"))
                .containsAll(droppedFunctions);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM legal_aceptacion_lotes", Long.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT max(version::int) FROM flyway_schema_history WHERE success", Integer.class)).isEqualTo(46);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE NOT success", Long.class)).isZero();
    }

    /** A rolling deploy keeps the previous instance reading users: the migration gives up instead of queueing every login. */
    @Test
    void givesUpQuicklyWhenALiveTransactionHoldsUsersAndSucceedsOnRetry() throws Exception {
        DataSource source = database("v47_contended");
        migrate(source, "46");
        var jdbc = new JdbcTemplate(source);
        try (Connection reader = source.getConnection(); var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            reader.setAutoCommit(false);
            reader.createStatement().execute("SELECT count(*) FROM users");
            var migration = pool.submit(() -> migrate(source, "47"));
            try {
                assertThatThrownBy(() -> migration.get(30, java.util.concurrent.TimeUnit.SECONDS))
                        .isInstanceOf(java.util.concurrent.ExecutionException.class)
                        .rootCause().isInstanceOfSatisfying(SQLException.class,
                                failure -> assertThat(failure.getSQLState()).isEqualTo("55P03"));
            } finally {
                reader.rollback();
            }
        }
        assertThat(jdbc.queryForObject("SELECT max(version::int) FROM flyway_schema_history WHERE success", Integer.class)).isEqualTo(46);
        assertThat(jdbc.queryForObject("SELECT to_regclass('public.legal_aceptaciones') IS NOT NULL", Boolean.class)).isTrue();

        migrate(source, "47");
        assertThat(jdbc.queryForObject("SELECT max(version::int) FROM flyway_schema_history WHERE success", Integer.class)).isEqualTo(47);
    }

    @Test
    void ordinaryWorkshopDataSurvivesAndTheCatalogHoldsOnlyTheKeepList() {
        assertThat(droppedTables).hasSize(29);
        assertThat(droppedFunctions).hasSize(63);
        assertThat(ordinaryData(latest)).isEqualTo(oldDataSnapshot);
        assertThat(latest.queryForObject("SELECT count(*) FROM legal_acceptance", Long.class)).isOne();
        assertThat(latest.queryForObject("SELECT count(*) FROM legal_document", Long.class)).isOne();

        assertThat(names("SELECT relname FROM pg_class WHERE relnamespace='public'::regnamespace AND relkind IN ('r','p') AND relname LIKE 'legal\\_%'"))
                .isEqualTo(KEPT_TABLES);
        assertThat(names("SELECT proname FROM pg_proc WHERE pronamespace='public'::regnamespace AND proname LIKE 'legal\\_%'"))
                .isEqualTo(KEPT_FUNCTIONS);
        assertThat(names("SELECT relname FROM pg_class WHERE relnamespace='public'::regnamespace AND relkind='S' AND relname LIKE 'legal\\_%'"))
                .isEqualTo(KEPT_SEQUENCES);
        assertThat(names("SELECT DISTINCT tgname FROM pg_trigger WHERE NOT tgisinternal AND tgname LIKE '%legal%'"))
                .isEqualTo(KEPT_TRIGGERS);
        assertThat(names("SELECT conname FROM pg_constraint WHERE connamespace='public'::regnamespace AND conname LIKE '%legal%' AND conrelid::regclass::text NOT IN ('legal_document','legal_acceptance')"))
                .isEmpty();
        assertThat(names("SELECT indexname FROM pg_indexes WHERE schemaname='public' AND tablename LIKE 'legal\\_%' AND tablename NOT IN ('legal_document','legal_acceptance')"))
                .isEmpty();

        // plpgsql bodies are not dependency-checked: no live function may still name a dropped object.
        Set<String> dropped = new HashSet<>();
        dropped.addAll(droppedTables);
        dropped.addAll(droppedFunctions);
        dropped.add("reparacion_foto_atestaciones");
        List<java.util.Map<String, Object>> bodies = latest.queryForList(
                "SELECT proname, prosrc FROM pg_proc WHERE pronamespace='public'::regnamespace");
        assertThat(bodies).isNotEmpty();
        for (var body : bodies) {
            for (String name : dropped) {
                assertThat(Pattern.compile("\\b" + name + "\\b").matcher((String) body.get("prosrc")).find())
                        .as("function %s names dropped object %s", body.get("proname"), name).isFalse();
            }
        }
        assertThat(droppedTriggers).contains("trg_legal_users_identidad_inmutable_v29", "trg_legal_talleres_identidad_inmutable_v29");
    }

    @Test
    void keepsWhatLivingGuardsAndTheConsentModuleNeed() {
        assertThat(latest.queryForObject("SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname='uk_users_id_taller_id'", String.class))
                .isEqualTo("UNIQUE (id, taller_id)");
        assertThat(latest.queryForObject("SELECT obj_description('public.legal_exigir_read_committed'::regproc, 'pg_proc')", String.class))
                .contains("V47").contains("photo");
        assertThat(names("SELECT table_name FROM information_schema.tables WHERE table_schema='public' AND table_name IN ('reparacion_fotos_privadas','reparacion_foto_eliminaciones','cuenta_cierres','cuenta_borrado_lotes')"))
                .hasSize(4);
        // The redefined closure guard keeps SECURITY DEFINER, its search_path and no PUBLIC execute right.
        var guard = latest.queryForMap("SELECT prosecdef, proconfig::text AS config, provolatile::text AS volatility FROM pg_proc WHERE proname='cuenta_cierre_guard_v33'");
        assertThat(guard.get("prosecdef")).isEqualTo(true);
        assertThat((String) guard.get("config")).contains("search_path=pg_catalog, public, pg_temp");
        assertThat(guard.get("volatility")).isEqualTo("v");
        assertThat(latest.queryForObject(
                "SELECT has_function_privilege('public','public.cuenta_cierre_guard_v33()','EXECUTE')", Boolean.class)).isFalse();
    }

    @Test
    void theClosureGuardStillBlocksARestrictedWorkshopAndAllowsAnOpenOne() throws Exception {
        long restricted = latest.queryForObject("INSERT INTO talleres(nombre) VALUES('Restricted') RETURNING id", Long.class);
        long restrictedOwner = newUser(latest, restricted, "restricted");
        long open = latest.queryForObject("INSERT INTO talleres(nombre) VALUES('Open') RETURNING id", Long.class);
        restrict(restricted, restrictedOwner);

        assertThat(latest.queryForObject("SELECT cierre_estado FROM talleres WHERE id=?", String.class, restricted)).isEqualTo("RESTRINGIDO");
        assertThatThrownBy(() -> latest.update("INSERT INTO clientes(nombre,apellido,telefono,taller_id) VALUES('C','F','p',?)", restricted))
                .hasMessageContaining("operacion no disponible durante el cierre");
        assertThatThrownBy(() -> newUser(latest, restricted, "late"))
                .hasMessageContaining("operacion no disponible durante el cierre");
        assertThat(latest.queryForObject("SELECT count(*) FROM clientes WHERE taller_id=?", Long.class, restricted)).isZero();

        assertThat(latest.update("INSERT INTO clientes(nombre,apellido,telefono,taller_id) VALUES('C','F','p',?)", open)).isOne();
        assertThat(newUser(latest, open, "open-employee")).isPositive();
        assertThat(latest.queryForObject("SELECT count(*) FROM clientes WHERE taller_id=?", Long.class, open)).isOne();
    }

    @Test
    void aPrivatePhotoRowStillRequiresReadCommitted() throws Exception {
        UUID id = UUID.randomUUID();
        String sql = """
                INSERT INTO reparacion_fotos_privadas(id,reparacion_id,reparacion_original_id,taller_id,user_id,rol_wire,nombre,
                  mime_type,bytes,sha256,momento,estado,expira_en,retener_hasta,object_key,idempotency_key,atestacion_confirmada_en)
                VALUES('%s',%d,%d,%d,%d,'ADMIN','Photo','image/png',12,repeat('a',64),'INGRESO','AUTORIZADA',
                  statement_timestamp()+interval '15 minutes',statement_timestamp()+interval '1 day','ordenfix-private/%s','k-%s',statement_timestamp())
                """.formatted(id, repair, repair, workshop, user, id, id);
        try (Connection connection = latestSource.getConnection()) {
            connection.setAutoCommit(false);
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            assertThatThrownBy(() -> connection.createStatement().execute(sql))
                    .isInstanceOfSatisfying(SQLException.class, failure -> assertThat(failure.getSQLState()).isEqualTo("25001"))
                    .hasMessageContaining("READ COMMITTED");
            connection.rollback();
        }
        try (Connection connection = latestSource.getConnection()) {
            connection.setAutoCommit(false);
            connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            connection.createStatement().execute(sql);
            connection.commit();
        }
        assertThat(latest.queryForObject("SELECT count(*) FROM reparacion_fotos_privadas WHERE id=?", Long.class, id)).isOne();
    }

    private static void restrict(long workshopId, long owner) throws Exception {
        try (Connection connection = latestSource.getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.execute("SELECT pg_advisory_xact_lock(hashtextextended('" + CLOSURE_PREFIX + workshopId + "',0))");
                statement.execute("UPDATE users SET token_version=token_version+1 WHERE taller_id=" + workshopId);
                UUID reference = UUID.randomUUID();
                statement.execute("""
                        INSERT INTO cuenta_cierres(referencia,taller_id,titular_id,generacion,estado,politica,confirmado_en,reversible_hasta,eliminacion_prevista_en)
                        SELECT '%s',%d,%d,1,'RESTRINGIDO','ordenfix-cierre/1',c,c+interval '168 hours',c+interval '168 hours'+interval '720 hours'
                        FROM (SELECT clock_timestamp()-interval '1 minute' AS c) t
                        """.formatted(reference, workshopId, owner));
                statement.execute("""
                        UPDATE talleres SET cierre_estado='RESTRINGIDO',cierre_version=1,cierre_referencia='%s',
                          cierre_confirmado_en=c.confirmado_en,cierre_reversible_hasta=c.reversible_hasta,
                          cierre_eliminacion_prevista_en=c.eliminacion_prevista_en
                        FROM cuenta_cierres c WHERE c.referencia='%s' AND talleres.id=%d
                        """.formatted(reference, reference, workshopId));
            }
            connection.commit();
        }
    }

    private static Set<String> ordinaryData(JdbcTemplate jdbc) {
        Set<String> rows = new HashSet<>();
        for (String table : List.of("talleres", "users", "clientes", "equipos", "reparaciones", "legal_document", "legal_acceptance")) {
            rows.addAll(jdbc.queryForList("SELECT '" + table + ":' || to_jsonb(t)::text FROM " + table + " t", String.class));
        }
        return rows;
    }

    private static Set<String> names(String sql) {
        return names(latest, sql);
    }

    private static Set<String> names(JdbcTemplate jdbc, String sql) {
        return new HashSet<>(jdbc.queryForList(sql, String.class));
    }

    private static DataSource database(String name) {
        admin.execute("CREATE DATABASE " + name);
        String url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + name);
        return new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static void migrate(DataSource source, String target) {
        var configuration = Flyway.configure().dataSource(source).locations("classpath:db/migration");
        if (target != null) configuration.target(target);
        configuration.load().migrate();
    }

    private static long newUser(JdbcTemplate jdbc, long tallerId, String label) {
        return jdbc.queryForObject("""
                INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version)
                VALUES(?,?,'x','ADMIN',?,true,true,0) RETURNING id
                """, Long.class, label + "-" + UUID.randomUUID(), label.toLowerCase() + "-" + UUID.randomUUID() + "@synthetic.invalid", tallerId);
    }

    private static long newRepair(JdbcTemplate jdbc, long tallerId) {
        long customer = jdbc.queryForObject("INSERT INTO clientes(nombre,apellido,telefono,taller_id) VALUES('C','F','p',?) RETURNING id", Long.class, tallerId);
        long equipment = jdbc.queryForObject("INSERT INTO equipos(marca,modelo,cliente_id,taller_id) VALUES('M','X',?,?) RETURNING id", Long.class, customer, tallerId);
        return jdbc.queryForObject("INSERT INTO reparaciones(descripcion_problema,estado,equipo_id,taller_id) VALUES('F','INGRESADO',?,?) RETURNING id",
                Long.class, equipment, tallerId);
    }
}
