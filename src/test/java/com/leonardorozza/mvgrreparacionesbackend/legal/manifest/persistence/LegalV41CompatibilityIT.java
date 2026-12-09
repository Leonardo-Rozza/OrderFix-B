package com.leonardorozza.mvgrreparacionesbackend.legal.manifest.persistence;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;

import com.leonardorozza.mvgrreparacionesbackend.legal.manifest.core.LegalManifestIssueCode;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

/** Canonical V41 migrated/restored accreditation and fail-closed delta/history controls. */
@Testcontainers
@Timeout(180)
class LegalV41CompatibilityIT {
    @Container static final PostgreSQLContainer PG = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("v41_source").withUsername("owner").withPassword("synthetic-v41-owner");
    private static final List<Database> CURRENT = new ArrayList<>();
    private static final String EXECUTOR = "v41_profile_executor";
    private static final String MEASURE_SQL = """
            SELECT pg_catalog.jsonb_build_object(
              'tables', (SELECT jsonb_agg(jsonb_build_array(c.relname,c.relkind,c.relpersistence,c.relrowsecurity,
                  c.relforcerowsecurity,c.relispartition,c.relreplident,c.reloptions,
                  c.relowner=(SELECT relowner FROM pg_class WHERE oid='public.flyway_schema_history'::regclass),
                  EXISTS(SELECT 1 FROM pg_inherits i WHERE i.inhrelid=c.oid OR i.inhparent=c.oid),
                  EXISTS(SELECT 1 FROM pg_rewrite r WHERE r.ev_class=c.oid),
                  EXISTS(SELECT 1 FROM pg_policy p WHERE p.polrelid=c.oid),
                  (SELECT jsonb_agg(jsonb_build_array(a.grantee=c.relowner,a.grantor=c.relowner,a.privilege_type,a.is_grantable)
                      ORDER BY a.grantee=c.relowner,a.grantor=c.relowner,a.privilege_type,a.is_grantable)
                    FROM aclexplode(COALESCE(c.relacl,acldefault('r',c.relowner))) a)) ORDER BY c.relname)
                FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
                WHERE n.nspname='public' AND c.relname IN ('reparacion_email_eventos')),
              'dependencies', (SELECT jsonb_agg(jsonb_build_array(c.relname,c.relkind,c.relpersistence,c.relrowsecurity,
                  c.relforcerowsecurity,c.relispartition,c.relowner=(SELECT relowner FROM pg_class WHERE oid='public.flyway_schema_history'::regclass),
                  EXISTS(SELECT 1 FROM pg_inherits i WHERE i.inhrelid=c.oid OR i.inhparent=c.oid),
                  EXISTS(SELECT 1 FROM pg_rewrite r WHERE r.ev_class=c.oid),
                  EXISTS(SELECT 1 FROM pg_policy p WHERE p.polrelid=c.oid)))
                FROM pg_class c WHERE c.oid='public.reparaciones'::regclass),
              'columns', (SELECT jsonb_agg(jsonb_build_array(c.relname,a.attnum,a.attname,
                  format_type(a.atttypid,a.atttypmod),a.attnotnull,a.attidentity,a.attgenerated,a.attisdropped,
                  a.attstorage,a.attcompression,(SELECT array_agg(opt ORDER BY ord) FROM unnest(a.attoptions) WITH ORDINALITY attopt(opt,ord) /* PG18 pgdg per-column creation stamp, not schema */ WHERE opt !~ '^pg_attver=[0-9]+$'),a.attndims,a.attislocal,a.attinhcount,a.atthasmissing,a.attmissingval,cn.nspname,co.collname,pg_get_expr(d.adbin,d.adrelid),
                  (SELECT jsonb_agg(jsonb_build_array(acl.grantee=c.relowner,acl.grantor=c.relowner,acl.privilege_type,acl.is_grantable)
                      ORDER BY acl.grantee=c.relowner,acl.grantor=c.relowner,acl.privilege_type,acl.is_grantable)
                    FROM aclexplode(a.attacl) acl))
                  ORDER BY c.relname,a.attnum)
                FROM pg_attribute a JOIN pg_class c ON c.oid=a.attrelid JOIN pg_namespace n ON n.oid=c.relnamespace
                LEFT JOIN pg_attrdef d ON d.adrelid=a.attrelid AND d.adnum=a.attnum
                LEFT JOIN pg_collation co ON co.oid=a.attcollation LEFT JOIN pg_namespace cn ON cn.oid=co.collnamespace
                WHERE n.nspname='public' AND c.relname IN ('reparacion_email_eventos') AND a.attnum>0),
              'constraints', (SELECT jsonb_agg(jsonb_build_array(c.relname,k.conname,k.contype,k.convalidated,
                  k.condeferrable,k.condeferred,k.conislocal,k.coninhcount,k.connoinherit,k.conparentid<>0,k.conindid::regclass::text,pg_get_constraintdef(k.oid,true),
                  (SELECT jsonb_agg(jsonb_build_array(tn.nspname,tr.relname,t.tgenabled,t.tgtype,t.tgdeferrable,
                      t.tginitdeferred,t.tgparentid<>0,t.tgnargs,encode(t.tgargs,'escape'),t.tgattr::text,
                      pg_get_expr(t.tgqual,t.tgrelid),pn.nspname,p.proname,oidvectortypes(p.proargtypes),replace(pg_get_triggerdef(t.oid,true),t.tgname,'RI_TRIGGER'))
                      ORDER BY tn.nspname,tr.relname,t.tgtype,pn.nspname,p.proname)
                    FROM pg_trigger t JOIN pg_class tr ON tr.oid=t.tgrelid JOIN pg_namespace tn ON tn.oid=tr.relnamespace
                    JOIN pg_proc p ON p.oid=t.tgfoid JOIN pg_namespace pn ON pn.oid=p.pronamespace
                    WHERE t.tgconstraint=k.oid AND t.tgisinternal)) ORDER BY c.relname,k.conname)
                FROM pg_constraint k JOIN pg_class c ON c.oid=k.conrelid JOIN pg_namespace n ON n.oid=c.relnamespace
                WHERE n.nspname='public' AND (c.relname='reparacion_email_eventos' OR (c.relname='reparaciones' AND k.conname='uq_reparaciones_id_taller'))),
              'indexes', (SELECT jsonb_agg(jsonb_build_array(c.relname,idx.relname,idx.relkind,idx.relpersistence,
                  am.amname,idx.reloptions,idx.relowner=(SELECT relowner FROM pg_class WHERE oid='public.flyway_schema_history'::regclass),i.indisunique,i.indnullsnotdistinct,i.indisprimary,i.indisexclusion,
                  i.indimmediate,i.indisclustered,i.indisvalid,i.indcheckxmin,i.indisready,i.indislive,i.indisreplident,
                  i.indnatts,i.indnkeyatts,i.indkey::text,i.indcollation::text,(SELECT jsonb_agg(jsonb_build_array(onsp.nspname,opc.opcname) ORDER BY ord) FROM unnest(i.indclass::oid[]) WITH ORDINALITY cls(oid,ord) JOIN pg_opclass opc ON opc.oid=cls.oid JOIN pg_namespace onsp ON onsp.oid=opc.opcnamespace),i.indoption::text,
                  pg_get_indexdef(i.indexrelid)) ORDER BY c.relname,idx.relname)
                FROM pg_index i JOIN pg_class c ON c.oid=i.indrelid JOIN pg_class idx ON idx.oid=i.indexrelid
                JOIN pg_namespace n ON n.oid=c.relnamespace JOIN pg_am am ON am.oid=idx.relam
                WHERE n.nspname='public' AND (c.relname='reparacion_email_eventos' OR (c.relname='reparaciones' AND idx.relname='uq_reparaciones_id_taller'))),
              'triggers', (SELECT jsonb_agg(jsonb_build_array(n.nspname,c.relname,t.tgname,t.tgenabled,
                  t.tgparentid<>0,t.tgtype,t.tgnargs,encode(t.tgargs,'escape'),t.tgdeferrable,t.tginitdeferred,
                  t.tgoldtable,t.tgnewtable,t.tgattr::text,pg_get_triggerdef(t.oid,true)) ORDER BY c.relname,t.tgname)
                FROM pg_trigger t JOIN pg_class c ON c.oid=t.tgrelid JOIN pg_namespace n ON n.oid=c.relnamespace
                WHERE n.nspname='public' AND c.relname='reparacion_email_eventos' AND NOT t.tgisinternal)
            )::text
            """;

    @BeforeAll static void prepare() throws Exception {
        var root = database("v41_source").jdbc();
        root.execute("CREATE ROLE " + EXECUTOR + " LOGIN PASSWORD 'synthetic-v41-executor' NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS");
        for (String locale : List.of("C", "en_US.utf8")) {
            String suffix = locale.replace('.', '_').toLowerCase(java.util.Locale.ROOT);
            String name = "ordenfix_legal_acceptance_v41_" + suffix;
            command("createdb", "--host=/var/run/postgresql", "--username=owner", "--template=template0", "--lc-collate=" + locale, "--lc-ctype=" + locale, name);
            Database migrated = database(name);
            Flyway.configure().dataSource(migrated.source()).locations("classpath:db/migration").target("41").load().migrate();
            command("pg_dump", "--host=/var/run/postgresql", "--username=owner", "--dbname=" + name, "--format=custom", "--file=/tmp/v41.dump");
            command("createdb", "--host=/var/run/postgresql", "--username=owner", "--template=template0", "--lc-collate=" + locale, "--lc-ctype=" + locale, name + "_restored");
            command("pg_restore", "--host=/var/run/postgresql", "--username=owner", "--dbname=" + name + "_restored", "--exit-on-error", "--single-transaction", "--no-owner", "/tmp/v41.dump");
            for (Database db : List.of(migrated, database(name + "_restored"))) {
                CURRENT.add(db);
                String raw = db.jdbc().queryForObject(MEASURE_SQL, String.class);
                System.out.println("V41_DELTA_RAW " + db.name() + "=" + raw);
                System.out.println("V41_DELTA_SHA256 " + db.name() + "=" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8))));
                System.out.println("V41_CHECKSUM " + db.name() + "=" + db.jdbc().queryForObject("SELECT checksum FROM flyway_schema_history WHERE version='41'", Integer.class));
                db.jdbc().execute("GRANT CONNECT ON DATABASE " + db.name() + " TO " + EXECUTOR);
                db.jdbc().execute("GRANT USAGE ON SCHEMA public TO " + EXECUTOR);
                db.jdbc().execute("GRANT SELECT ON flyway_schema_history TO " + EXECUTOR);
                db.jdbc().execute("GRANT EXECUTE ON FUNCTION " + LegalV38ProfileErasureSchema.ENTRY_SIGNATURE + "," + LegalV37OperationalDeletionSchema.ENTRY_SIGNATURE + " TO " + EXECUTOR);
            }
        }
    }

    @Test void exactProfilesAccreditEveryConsumerWithoutDml() {
        for (Database db : CURRENT) {
            var metrics = LegalJdbcMetricsSupport.instrument(db.source(), Duration.ZERO);
            var jdbc = new JdbcTemplate(metrics.dataSource());
            assertThatCode(() -> verifyConsumers(jdbc)).doesNotThrowAnyException();
            assertThat(LegalV41RepairReadySchema.snapshot(jdbc)).isEqualTo(db.name().endsWith("_restored") ? LegalV41RepairReadySchema.RESTORED : LegalV41RepairReadySchema.MIGRATED);
            assertThat(new LegalV29AcceptanceSchemaVerifier(jdbc, "public").workshopClosureSchemaVersion()).isEqualTo(41);
            assertThat(metrics.snapshot().executions(LegalJdbcMetricsSupport.Category.DML)).isZero();
            var restricted = new JdbcTemplate(new DriverManagerDataSource(db.url(), EXECUTOR, "synthetic-v41-executor"));
            LegalV38ProfileErasureSchema.require(restricted);
            LegalV37OperationalDeletionSchema.require(restricted);
            assertNoEventPrivileges(restricted);
        }
    }

    @Test void removingV41HistoryCannotMasqueradeAsV40() {
        for (Database db : CURRENT) rollbackMutation(db, "DELETE FROM flyway_schema_history WHERE version='41'");
    }

    @ParameterizedTest(name = "all V41 profiles reject {0}")
    @ValueSource(strings = {
            "UPDATE flyway_schema_history SET checksum=checksum+1 WHERE version='41'",
            "UPDATE flyway_schema_history SET script='V41__unknown.sql' WHERE version='41'",
            "UPDATE flyway_schema_history SET type='JDBC' WHERE version='41'",
            "UPDATE flyway_schema_history SET success=false WHERE version='41'",
            "UPDATE flyway_schema_history SET installed_rank=100 WHERE version='40'",
            "DELETE FROM flyway_schema_history WHERE version='39'",
            "INSERT INTO flyway_schema_history(installed_rank,version,description,type,script,checksum,installed_by,execution_time,success) SELECT max(installed_rank)+1,'41','duplicate','SQL','V41__repair_ready_email.sql',checksum,current_user,1,true FROM flyway_schema_history WHERE version='41' GROUP BY checksum",
            "INSERT INTO flyway_schema_history(installed_rank,version,description,type,script,checksum,installed_by,execution_time,success) SELECT max(installed_rank)+1,'42','future','SQL','V42__future.sql',1,current_user,1,true FROM flyway_schema_history",
            "ALTER TABLE reparacion_email_eventos ADD COLUMN untrusted text",
            "ALTER TABLE reparacion_email_eventos DROP COLUMN created_at",
            "ALTER TABLE reparacion_email_eventos ALTER COLUMN id TYPE text USING id::text",
            "ALTER TABLE reparacion_email_eventos ALTER COLUMN taller_id DROP NOT NULL",
            "ALTER TABLE reparacion_email_eventos ALTER COLUMN reparacion_id TYPE integer",
            "ALTER TABLE reparacion_email_eventos ALTER COLUMN evento SET DEFAULT 'COMPLETADO'",
            "ALTER TABLE reparacion_email_eventos ALTER COLUMN created_at TYPE timestamp without time zone",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT reparacion_email_eventos_evento_check; ALTER TABLE reparacion_email_eventos ADD CONSTRAINT reparacion_email_eventos_evento_check CHECK(evento<>'COMPLETADO')",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT reparacion_email_eventos_estado_check; ALTER TABLE reparacion_email_eventos ADD CONSTRAINT reparacion_email_eventos_estado_check CHECK(estado='PENDIENTE')",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT uq_reparacion_email_evento; ALTER TABLE reparacion_email_eventos ADD CONSTRAINT uq_reparacion_email_evento UNIQUE(taller_id,reparacion_id,evento) DEFERRABLE",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT uq_reparacion_email_evento; ALTER TABLE reparacion_email_eventos ADD CONSTRAINT uq_reparacion_email_evento UNIQUE NULLS NOT DISTINCT(taller_id,reparacion_id,evento)",
            "ALTER TABLE reparacion_email_eventos ALTER CONSTRAINT fk_reparacion_email_pertenencia DEFERRABLE",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT fk_reparacion_email_pertenencia; ALTER TABLE reparacion_email_eventos ADD CONSTRAINT fk_reparacion_email_pertenencia FOREIGN KEY(reparacion_id,taller_id) REFERENCES reparaciones(id,taller_id) ON DELETE CASCADE NOT VALID",
            "CREATE INDEX untrusted_event_index ON reparacion_email_eventos(estado)",
            "ALTER TABLE reparacion_email_eventos SET UNLOGGED",
            "CREATE POLICY unexpected_event_policy ON reparacion_email_eventos USING(true)",
            "CREATE TABLE public.untrusted_event_child() INHERITS(public.reparacion_email_eventos)",
            "ALTER TABLE reparacion_email_eventos ALTER COLUMN evento TYPE text",
            "ALTER TABLE reparacion_email_eventos ALTER COLUMN estado DROP NOT NULL",
            "ALTER TABLE reparacion_email_eventos ALTER COLUMN created_at SET DEFAULT now()",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT reparacion_email_eventos_evento_check",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT reparacion_email_eventos_estado_check",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT reparacion_email_eventos_pkey",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT uq_reparacion_email_evento",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT uq_reparacion_email_evento; ALTER TABLE reparacion_email_eventos ADD CONSTRAINT uq_reparacion_email_evento UNIQUE(reparacion_id,evento)",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT uq_reparacion_email_evento; CREATE UNIQUE INDEX uq_reparacion_email_evento ON reparacion_email_eventos(taller_id,reparacion_id,evento) WHERE estado='PENDIENTE'",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT fk_reparacion_email_pertenencia",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT fk_reparacion_email_pertenencia; ALTER TABLE reparacion_email_eventos ADD CONSTRAINT fk_reparacion_email_pertenencia FOREIGN KEY(reparacion_id) REFERENCES reparaciones(id) ON DELETE CASCADE",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT fk_reparacion_email_pertenencia; ALTER TABLE reparacion_email_eventos ADD CONSTRAINT fk_reparacion_email_pertenencia FOREIGN KEY(reparacion_id,taller_id) REFERENCES reparaciones(id,taller_id)",
            "ALTER TABLE reparaciones DROP CONSTRAINT uq_reparaciones_id_taller CASCADE",
            "ALTER INDEX uq_reparaciones_id_taller SET (fillfactor=70)",
            "ALTER INDEX uq_reparacion_email_evento RENAME TO unknown_event_index",
            "ALTER TABLE reparacion_email_eventos DISABLE TRIGGER ALL",
            "ALTER TABLE reparaciones DISABLE TRIGGER ALL",
            "ALTER TABLE reparacion_email_eventos ENABLE ROW LEVEL SECURITY",
            "ALTER TABLE reparacion_email_eventos FORCE ROW LEVEL SECURITY",
            "CREATE RULE event_rule AS ON INSERT TO reparacion_email_eventos DO ALSO SELECT 1",
            "CREATE FUNCTION public.untrusted_event_trigger() RETURNS trigger LANGUAGE plpgsql AS 'BEGIN RETURN NEW; END'; CREATE TRIGGER unexpected BEFORE INSERT ON reparacion_email_eventos FOR EACH ROW EXECUTE FUNCTION untrusted_event_trigger()",
            "ALTER TABLE reparacion_email_eventos OWNER TO v41_profile_executor",
            "GRANT SELECT ON reparacion_email_eventos TO PUBLIC",
            "GRANT SELECT(estado) ON reparacion_email_eventos TO v41_profile_executor",
            "ALTER TABLE equipos DROP CONSTRAINT ck_equipos_tipo",
            "ALTER TABLE cobros DROP CONSTRAINT uq_cobros_taller_reparacion_operacion",
            "ALTER TABLE cuenta_perfil_bajas DISABLE TRIGGER USER",
            "ALTER TABLE reparacion_fotos_privadas DISABLE TRIGGER USER"
    })
    void mutatedCatalogOrHistoryFailsClosed(String mutation) {
        for (Database db : CURRENT) rollbackMutation(db, mutation);
    }


    @ParameterizedTest
    @ValueSource(ints = {27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40})
    void everyOlderHistoryRequiresTheWholeV41DeltaAbsent(int version) throws Exception {
        String name = "ordenfix_legal_acceptance_before41_" + version;
        command("createdb", "--host=/var/run/postgresql", "--username=owner", "--template=template0", name);
        Database db = database(name);
        Flyway.configure().dataSource(db.source()).locations("classpath:db/migration").target(Integer.toString(version)).load().migrate();
        for (String mutation : List.of(
                "CREATE TABLE public.reparacion_email_eventos(id uuid)",
                "ALTER TABLE public.reparaciones ADD CONSTRAINT uq_reparaciones_id_taller UNIQUE(id,taller_id)",
                "CREATE UNIQUE INDEX uq_reparaciones_id_taller ON reparaciones(id,taller_id)")) {
            new TransactionTemplate(new DataSourceTransactionManager(db.source())).executeWithoutResult(status -> {
                assertThatCode(() -> new LegalV29AcceptanceSchemaVerifier(db.jdbc(), "public").workshopClosureSchemaVersion()).doesNotThrowAnyException();
                db.jdbc().execute(mutation);
                assertSchemaDrift(() -> new LegalV29AcceptanceSchemaVerifier(db.jdbc(), "public").workshopClosureSchemaVersion());
                status.setRollbackOnly();
            });
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"RI_FKey_check_ins", "RI_FKey_check_upd", "RI_FKey_cascade_del", "RI_FKey_noaction_upd"})
    void everyNewInternalForeignKeyTriggerMustRemainEnabled(String function) {
        for (Database db : CURRENT) {
            String disable = db.jdbc().queryForObject("""
                    SELECT format('ALTER TABLE %s DISABLE TRIGGER %I',t.tgrelid::regclass,t.tgname)
                      FROM pg_trigger t JOIN pg_constraint k ON k.oid=t.tgconstraint JOIN pg_proc p ON p.oid=t.tgfoid
                     WHERE k.conname='fk_reparacion_email_pertenencia' AND t.tgisinternal AND p.proname=?
                    """, String.class, function);
            rollbackMutation(db, disable);
        }
    }

    @Test void restrictedLegalAndPhotoRolesReceiveNoEventCapabilities() {
        for (Database db : CURRENT) {
            String role = "v41_photo_" + db.name();
            var credentials = LegalRestrictedAcceptanceRoleFixture.provision(db.jdbc(), role, "synthetic-v41-photo");
            var legal = new JdbcTemplate(new DriverManagerDataSource(credentials.jdbcUrl(), credentials.username(), credentials.password()));
            new LegalAcceptancePrivilegeVerifier(legal, role, "public").verify();
            assertNoEventPrivileges(legal);
            db.jdbc().execute("GRANT SELECT,INSERT ON public.reparacion_fotos_privadas,public.reparacion_foto_atestaciones TO " + role);
            db.jdbc().execute("GRANT UPDATE(estado,asset_id,asset_version,lease_id,lease_hasta,asociada_en) ON public.reparacion_fotos_privadas TO " + role);
            db.jdbc().execute("GRANT SELECT(id,taller_id),UPDATE(id) ON public.reparaciones TO " + role);
            db.jdbc().execute("GRANT SELECT(cierre_estado) ON public.talleres TO " + role);
            db.jdbc().execute("GRANT EXECUTE ON FUNCTION public.foto_privada_insert_guard_v30(),public.foto_atestacion_insert_guard_v30(),public.foto_privada_completa_v30(),public.foto_privada_update_guard_v30() TO " + role);
            LegalPrivatePhotoOperationsIT.grantDeletionEvidence(db.jdbc(), role);
            var photo = new JdbcTemplate(new DriverManagerDataSource(credentials.jdbcUrl(), credentials.username(), credentials.password()));
            assertThatCode(() -> new LegalAcceptancePrivilegeVerifier(photo, role, "public", true).verify()).doesNotThrowAnyException();
            LegalPrivatePhotoSchema.requireDeletionReceipts(photo);
            assertNoEventPrivileges(photo);
        }
    }

    private static void rollbackMutation(Database db, String mutation) {
        new TransactionTemplate(new DataSourceTransactionManager(db.source())).executeWithoutResult(status -> {
            db.jdbc().execute(mutation);
            assertSchemaDrift(() -> new LegalV29AcceptanceSchemaVerifier(db.jdbc(), "public").verify());
            assertSchemaDrift(() -> LegalV38ProfileErasureSchema.require(db.jdbc()));
            assertSchemaDrift(() -> LegalV37OperationalDeletionSchema.require(db.jdbc()));
            if (!mutation.startsWith("ALTER TABLE equipos") && !mutation.startsWith("ALTER TABLE cobros")
                    && !mutation.startsWith("ALTER TABLE cuenta_perfil_bajas"))
                if (mutation.startsWith("ALTER TABLE reparacion_fotos_privadas"))
                    assertThatThrownBy(() -> LegalPrivatePhotoSchema.requireDeletionReceipts(db.jdbc())).isInstanceOf(IllegalStateException.class);
                else assertSchemaDrift(() -> LegalPrivatePhotoSchema.requireDeletionReceipts(db.jdbc()));
            status.setRollbackOnly();
        });
    }

    private static void assertNoEventPrivileges(JdbcTemplate jdbc) {
        for (String privilege : List.of("SELECT", "INSERT", "UPDATE", "DELETE", "TRUNCATE", "REFERENCES", "TRIGGER"))
            assertThat(jdbc.queryForObject("SELECT has_table_privilege(current_user,'public.reparacion_email_eventos',?)", Boolean.class, privilege)).isFalse();
        for (String privilege : List.of("SELECT", "INSERT", "UPDATE", "REFERENCES"))
            assertThat(jdbc.queryForObject("SELECT has_any_column_privilege(current_user,'public.reparacion_email_eventos',?)", Boolean.class, privilege)).isFalse();
    }

    private static void verifyConsumers(JdbcTemplate jdbc) {
        new LegalV27SchemaVerifier(jdbc, "public").verify();
        new LegalV27ImportSchemaVerifier(jdbc, "public").verify();
        new LegalEditorialSchemaVerifier(jdbc, "public").verify();
        new LegalV28AggregateSchemaVerifier(jdbc, "public").verify();
        new LegalV29AcceptanceSchemaVerifier(jdbc, "public").verify();
        new LegalRegistrationSchemaVerifier(jdbc, "public").verify();
        LegalPrivatePhotoSchema.requireDeletionReceipts(jdbc);
        LegalV37OperationalDeletionSchema.require(jdbc);
        LegalV38ProfileErasureSchema.require(jdbc);
    }

    private static void assertSchemaDrift(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOf(LegalEditorialOperationalException.class)
                .satisfies(failure -> assertThat(((LegalEditorialOperationalException) failure).issue().code()).isEqualTo(LegalManifestIssueCode.SCHEMA_DRIFT));
    }

    private static Database database(String name) {
        String url = "jdbc:postgresql://" + PG.getHost() + ":" + PG.getMappedPort(5432) + "/" + name;
        var source = new DriverManagerDataSource(url, PG.getUsername(), PG.getPassword());
        return new Database(name, url, source, new JdbcTemplate(source));
    }

    private static void command(String... arguments) throws Exception {
        String[] bounded = new String[arguments.length + 4];
        System.arraycopy(new String[]{"timeout", "-s", "KILL", "45"}, 0, bounded, 0, 4);
        System.arraycopy(arguments, 0, bounded, 4, arguments.length);
        var result = PG.execInContainer(bounded);
        assertThat(result.getExitCode()).as("%s: %s", arguments[0], result.getStderr()).isZero();
    }

    private record Database(String name, String url, DataSource source, JdbcTemplate jdbc) { }
}
