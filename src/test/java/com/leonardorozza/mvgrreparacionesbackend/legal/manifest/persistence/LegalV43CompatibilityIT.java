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

/** Canonical V43 migrated/restored accreditation and fail-closed delta/history controls. */
@Testcontainers
@Timeout(180)
class LegalV43CompatibilityIT {
    @Container static final PostgreSQLContainer PG = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("v43_source").withUsername("owner").withPassword("synthetic-v43-owner");
    private static final List<Database> CURRENT = new ArrayList<>();
    private static final List<List<Database>> UPGRADES = new ArrayList<>();
    private static final String EXECUTOR = "v43_profile_executor";


    @BeforeAll static void prepare() throws Exception {
        var root = database("v43_source").jdbc();
        root.execute("CREATE ROLE " + EXECUTOR + " LOGIN PASSWORD 'synthetic-v43-executor' NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS");
        for (String locale : List.of("C", "en_US.utf8")) {
            String suffix = locale.replace('.', '_').toLowerCase(java.util.Locale.ROOT);
            String name = "ordenfix_legal_acceptance_v43_" + suffix;
            command("createdb", "--host=/var/run/postgresql", "--username=owner", "--template=template0", "--lc-collate=" + locale, "--lc-ctype=" + locale, name);
            Database migrated = database(name);
            Flyway.configure().dataSource(migrated.source()).locations("classpath:db/migration").target("42").load().migrate();
            seedLegacyPayment(migrated.jdbc());
            Flyway.configure().dataSource(migrated.source()).locations("classpath:db/migration").target("43").load().migrate();
            String emptyName = name + "_empty";
            command("createdb", "--host=/var/run/postgresql", "--username=owner", "--template=template0", "--lc-collate=" + locale, "--lc-ctype=" + locale, emptyName);
            Database empty = database(emptyName);
            Flyway.configure().dataSource(empty.source()).locations("classpath:db/migration").target("43").load().migrate();
            System.out.println("V43_EMPTY_RAW=" + LegalV43PaidSubscriptionSchema.rawSnapshot(empty.jdbc()));
            System.out.println("V43_POPULATED_RAW=" + LegalV43PaidSubscriptionSchema.rawSnapshot(migrated.jdbc()));
            UPGRADES.add(List.of(empty, migrated));
            command("pg_dump", "--host=/var/run/postgresql", "--username=owner", "--dbname=" + name, "--format=custom", "--file=/tmp/v43.dump");
            command("createdb", "--host=/var/run/postgresql", "--username=owner", "--template=template0", "--lc-collate=" + locale, "--lc-ctype=" + locale, name + "_restored");
            command("pg_restore", "--host=/var/run/postgresql", "--username=owner", "--dbname=" + name + "_restored", "--exit-on-error", "--single-transaction", "--no-owner", "/tmp/v43.dump");
            for (Database db : List.of(migrated, database(name + "_restored"))) {
                CURRENT.add(db);
                String raw = LegalV43PaidSubscriptionSchema.rawSnapshot(db.jdbc());
                recordRawProfile(db.jdbc(), db.name());
                System.out.println("V43_DELTA_RAW " + db.name() + "=" + raw);
                System.out.println("V43_DELTA_SHA256 " + db.name() + "=" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8))));
                System.out.println("V43_CHECKSUM " + db.name() + "=" + db.jdbc().queryForObject("SELECT checksum FROM flyway_schema_history WHERE version='43'", Integer.class));
                db.jdbc().execute("GRANT CONNECT ON DATABASE " + db.name() + " TO " + EXECUTOR);
                db.jdbc().execute("GRANT USAGE ON SCHEMA public TO " + EXECUTOR);
                db.jdbc().execute("GRANT SELECT ON flyway_schema_history TO " + EXECUTOR);
                db.jdbc().execute("GRANT EXECUTE ON FUNCTION " + LegalV38ProfileErasureSchema.ENTRY_SIGNATURE + "," + LegalV37OperationalDeletionSchema.ENTRY_SIGNATURE + " TO " + EXECUTOR);
            }
        }
    }

    @Test void populatedUpgradesHaveTheSameExactMetadataAsFreshMigrations() {
        for (List<Database> pair : UPGRADES) {
            Database empty = pair.getFirst(), populated = pair.getLast();
            assertThat(LegalV43PaidSubscriptionSchema.snapshot(empty.jdbc())).isEqualTo(LegalV43PaidSubscriptionSchema.MIGRATED_METADATA);
            assertThat(LegalV43PaidSubscriptionSchema.snapshot(populated.jdbc())).isEqualTo(LegalV43PaidSubscriptionSchema.snapshot(empty.jdbc()));
            assertThat(populated.jdbc().queryForObject("SELECT count(*) FROM subscription_payments WHERE provider_link_id IS NULL AND approved_at IS NULL", Integer.class)).isEqualTo(1);
        }
    }

    @Test void exactProfilesAccreditEveryConsumerWithoutDml() {
        for (Database db : CURRENT) {
            var metrics = LegalJdbcMetricsSupport.instrument(db.source(), Duration.ZERO);
            var jdbc = new JdbcTemplate(metrics.dataSource());
            assertThatCode(() -> verifyConsumers(jdbc)).doesNotThrowAnyException();
            assertThat(LegalV43PaidSubscriptionSchema.snapshot(jdbc)).isIn(
                    LegalV43PaidSubscriptionSchema.MIGRATED_METADATA, LegalV43PaidSubscriptionSchema.RESTORED_METADATA);
            assertThat(new LegalV29AcceptanceSchemaVerifier(jdbc, "public").workshopClosureSchemaVersion()).isEqualTo(43);
            assertThat(metrics.snapshot().executions(LegalJdbcMetricsSupport.Category.DML)).isZero();
            var restricted = new JdbcTemplate(new DriverManagerDataSource(db.url(), EXECUTOR, "synthetic-v43-executor"));
            LegalV38ProfileErasureSchema.require(restricted);
            LegalV37OperationalDeletionSchema.require(restricted);
            assertNoEventPrivileges(restricted);
        }
    }

    @Test void removingV43HistoryCannotMasqueradeAsV42() {
        for (Database db : CURRENT) rollbackMutation(db, "DELETE FROM flyway_schema_history WHERE version='43'");
    }

    @ParameterizedTest(name = "all V43 profiles reject {0}")
    @ValueSource(strings = {
            "UPDATE flyway_schema_history SET checksum=checksum+1 WHERE version='43'",
            "UPDATE flyway_schema_history SET script='V43__unknown.sql' WHERE version='43'",
            "UPDATE flyway_schema_history SET type='JDBC' WHERE version='43'",
            "UPDATE flyway_schema_history SET success=false WHERE version='43'",
            "UPDATE flyway_schema_history SET installed_rank=100 WHERE version='40'",
            "DELETE FROM flyway_schema_history WHERE version='39'",
            "INSERT INTO flyway_schema_history(installed_rank,version,description,type,script,checksum,installed_by,execution_time,success) SELECT max(installed_rank)+1,'43','duplicate','SQL','V43__pro_paid_period_cancellation.sql',checksum,current_user,1,true FROM flyway_schema_history WHERE version='43' GROUP BY checksum",
            "INSERT INTO flyway_schema_history(installed_rank,version,description,type,script,checksum,installed_by,execution_time,success) SELECT max(installed_rank)+1,'44','future','SQL','V44__future.sql',1,current_user,1,true FROM flyway_schema_history",
            "ALTER TABLE reparacion_email_eventos ADD COLUMN untrusted text",
            "ALTER TABLE reparacion_email_eventos DROP COLUMN created_at",
            "ALTER TABLE reparacion_email_eventos ALTER COLUMN id TYPE text USING id::text",
            "ALTER TABLE reparacion_email_eventos ALTER COLUMN taller_id DROP NOT NULL",
            "ALTER TABLE reparacion_email_eventos ALTER COLUMN reparacion_id TYPE integer",
            "ALTER TABLE reparacion_email_eventos ALTER COLUMN evento SET DEFAULT 'COMPLETADO'",
            "ALTER TABLE reparacion_email_eventos ALTER COLUMN created_at TYPE timestamp without time zone",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT reparacion_email_eventos_evento_check; ALTER TABLE reparacion_email_eventos ADD CONSTRAINT reparacion_email_eventos_evento_check CHECK(evento<>'COMPLETADO') NOT VALID",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT ck_reparacion_email_estado; ALTER TABLE reparacion_email_eventos ADD CONSTRAINT ck_reparacion_email_estado CHECK(estado='PENDIENTE') NOT VALID",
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
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT ck_reparacion_email_estado",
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
            "ALTER TABLE reparacion_email_eventos OWNER TO v43_profile_executor",
            "GRANT SELECT ON reparacion_email_eventos TO PUBLIC",
            "GRANT SELECT(estado) ON reparacion_email_eventos TO v43_profile_executor",
            "ALTER TABLE equipos DROP CONSTRAINT ck_equipos_tipo",
            "ALTER TABLE reparacion_email_eventos DROP COLUMN lease_until",
            "ALTER TABLE reparacion_email_eventos ALTER COLUMN attempt_count DROP NOT NULL",
            "ALTER TABLE reparacion_email_eventos ALTER COLUMN available_at SET DEFAULT (CURRENT_TIMESTAMP + INTERVAL '1 hour')",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT ck_reparacion_email_lease",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT ck_reparacion_email_acceptance",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT ck_reparacion_email_attempt_count",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT ck_reparacion_email_attempt_state",
            "ALTER TABLE reparacion_email_eventos DROP CONSTRAINT ck_reparacion_email_estado",
            "DROP INDEX idx_reparacion_email_pending",
            "DROP INDEX idx_reparacion_email_lease_expiry",
            "ALTER TABLE cobros DROP CONSTRAINT uq_cobros_taller_reparacion_operacion",
            "ALTER TABLE cuenta_perfil_bajas DISABLE TRIGGER USER",
            "ALTER TABLE suscripciones ALTER COLUMN pro_paid_through TYPE timestamp without time zone",
            "ALTER TABLE subscription_payments ALTER COLUMN approved_at SET DEFAULT CURRENT_TIMESTAMP",
            "ALTER TABLE subscription_provider_links DROP COLUMN cancellation_confirmed_at",
            "ALTER TABLE suscripciones DROP CONSTRAINT ck_suscripcion_paid_metadata_v43",
            "ALTER TABLE suscripciones DROP CONSTRAINT fk_suscripcion_paid_provider_link_v43",
            "ALTER TABLE subscription_payments DROP CONSTRAINT fk_subscription_payment_provider_binding_v43",
            "ALTER TABLE subscription_payments DROP CONSTRAINT ck_subscription_payment_approved_metadata_v43",
            "DROP INDEX uq_subscription_payment_actual_evidence_v43",
            "ALTER TABLE subscription_provider_links DROP CONSTRAINT ck_subscription_provider_cancellation_v43",
            "ALTER TABLE subscription_provider_links DISABLE TRIGGER zz_subscription_provider_terminal_v43",
            "ALTER TABLE subscription_payments DISABLE TRIGGER zz_subscription_payment_paid_anchor_v43",
            "ALTER TABLE suscripciones DISABLE TRIGGER zz_suscripcion_paid_v43",
            "GRANT SELECT(pro_paid_through) ON suscripciones TO PUBLIC",
            "GRANT EXECUTE ON FUNCTION public.subscription_payment_paid_anchor_guard_v43() TO PUBLIC",
            "ALTER TABLE reparacion_fotos_privadas DISABLE TRIGGER USER"
    })
    void mutatedCatalogOrHistoryFailsClosed(String mutation) {
        for (Database db : CURRENT) rollbackMutation(db, mutation);
    }


    @Test void v42CannotHidePaidArtifactsWithoutV43History() throws Exception {
        String name = "v43_historical_v42";
        command("createdb", "--host=/var/run/postgresql", "--username=owner", "--template=template0", name);
        Database db = database(name);
        Flyway.configure().dataSource(db.source()).locations("classpath:db/migration").target("42").load().migrate();
        for (String mutation : List.of(
                "ALTER TABLE suscripciones ADD COLUMN pro_paid_through timestamptz",
                "ALTER TABLE suscripciones ADD COLUMN pro_paid_provider_link_id bigint",
                "ALTER TABLE subscription_payments ADD COLUMN approved_at timestamptz",
                "ALTER TABLE subscription_payments ADD COLUMN provider_link_id bigint",
                "ALTER TABLE subscription_provider_links ADD COLUMN cancellation_confirmed_at timestamptz",
                "CREATE FUNCTION public.suscripcion_paid_metadata_guard_v43() RETURNS trigger LANGUAGE plpgsql AS 'BEGIN RETURN NEW; END'",
                "CREATE INDEX uq_subscription_payment_actual_evidence_v43 ON subscription_payments(external_payment_id)",
                "ALTER TABLE suscripciones ADD CONSTRAINT ck_suscripcion_paid_metadata_v43 CHECK(true)",
                "CREATE TRIGGER zz_subscription_provider_terminal_v43 BEFORE INSERT ON subscription_provider_links FOR EACH ROW EXECUTE FUNCTION cuenta_cierre_guard_v33()")) {
            new TransactionTemplate(new DataSourceTransactionManager(db.source())).executeWithoutResult(status -> {
                assertThatCode(() -> verifyConsumers(db.jdbc())).doesNotThrowAnyException();
                db.jdbc().execute(mutation);
                assertSchemaDrift(() -> new LegalV29AcceptanceSchemaVerifier(db.jdbc(), "public").verify());
                status.setRollbackOnly();
            });
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"RI_FKey_check_ins", "RI_FKey_check_upd", "RI_FKey_restrict_del", "RI_FKey_noaction_upd"})
    void everyNewInternalForeignKeyTriggerMustRemainEnabled(String function) {
        for (Database db : CURRENT) {
            List<String> controls = db.jdbc().queryForList("""
                    SELECT format('ALTER TABLE %s DISABLE TRIGGER %I',t.tgrelid::regclass,t.tgname)
                      FROM pg_trigger t JOIN pg_constraint k ON k.oid=t.tgconstraint JOIN pg_proc p ON p.oid=t.tgfoid
                     WHERE k.conname IN ('fk_suscripcion_paid_provider_link_v43','fk_subscription_payment_provider_binding_v43')
                       AND t.tgisinternal AND p.proname=? ORDER BY k.conname,t.tgrelid::regclass::text
                    """, String.class, function);
            assertThat(controls).hasSize(2);
            for (String disable : controls) rollbackMutation(db, disable);
        }
    }

    @Test void restrictedLegalAndPhotoRolesReceiveNoEventCapabilities() {
        for (Database db : CURRENT) {
            String role = "v43_photo_" + db.name();
            var credentials = LegalRestrictedAcceptanceRoleFixture.provision(db.jdbc(), role, "synthetic-v43-photo");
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

    @Test void unchangedLegacyBlankIdentitiesRemainAuditableWithoutBecomingTrustedBindings() {
        for (Database db : CURRENT) withRollback(db, jdbc -> {
            PaidActor actor = legacyBlankActor(jdbc);
            reject(jdbc, "23514", "UPDATE subscription_provider_links SET cancellation_confirmed_at=now() WHERE id=?", actor.link());
            for (String identity : List.of("'verified-rewrite'", "NULL", "''"))
                reject(jdbc, "23514", "UPDATE subscription_provider_links SET external_subscription_id=" + identity + " WHERE id=?", actor.link());
            reject(jdbc, "23514", """
                    INSERT INTO subscription_provider_links(suscripcion_id,provider,external_subscription_id,
                      external_reference,idempotency_key,status,is_current,created_at,updated_at)
                    VALUES(?,'OTHER',' ','new-blank-ref','new-blank-key','pending',true,now(),now())
                    """, actor.subscription());
            PaidActor pending = paidActor(jdbc, false);
            reject(jdbc, "23514", "UPDATE subscription_provider_links SET external_subscription_id=' ' WHERE id=?", pending.link());
            assertUnchangedLegacyBlankObservation(jdbc, actor);
            restrict(jdbc, actor);
            assertUnchangedLegacyBlankObservation(jdbc, actor);
            reject(jdbc, "P0033", "UPDATE subscription_provider_links SET cancellation_confirmed_at=now() WHERE id=?", actor.link());
            reject(jdbc, "P0033", "UPDATE suscripciones SET pro_paid_through=now(),pro_paid_provider_link_id=? WHERE id=?", actor.link(), actor.subscription());
            assertThat(jdbc.queryForObject("SELECT pro_paid_through IS NULL AND pro_paid_provider_link_id IS NULL FROM suscripciones WHERE id=?", Boolean.class, actor.subscription())).isTrue();
        });
    }

    private static void assertUnchangedLegacyBlankObservation(JdbcTemplate jdbc, PaidActor actor) {
        RuntimeException observed = null;
        try {
            jdbc.update("""
                    UPDATE subscription_provider_links SET status='unknown',is_current=false,updated_at=now(),
                      last_reconciled_at=now(),last_reconciliation_status='FAILED',
                      last_reconciliation_error='synthetic unchanged-identity observation' WHERE id=?
                    """, actor.link());
        } catch (RuntimeException failure) { observed = failure; }
        if (observed != null) {
            Throwable cause = observed;
            while (cause != null && !(cause instanceof java.sql.SQLException)) cause = cause.getCause();
            assertThat(cause).as("the observed failure must be the actual blank-identity guard, not setup").isInstanceOf(java.sql.SQLException.class);
            assertThat(((java.sql.SQLException) cause).getSQLState()).isEqualTo("23514");
            assertThat(cause.getMessage()).contains("subscription provider identity is unavailable");
            System.err.println("V43_LEGACY_BLANK_EXPECTED_GUARD_FAILURE SQLSTATE=23514 message=subscription provider identity is unavailable");
        }
        assertThat(observed).as("unchanged legacy blank identity must retain ordinary audit/archive updates").isNull();
        assertThat(jdbc.queryForObject("SELECT external_subscription_id FROM subscription_provider_links WHERE id=?", String.class, actor.link())).isEqualTo(" ");
        assertThat(jdbc.queryForObject("SELECT cancellation_confirmed_at IS NULL FROM subscription_provider_links WHERE id=?", Boolean.class, actor.link())).isTrue();
    }

    private static PaidActor seedLegacyBlank(JdbcTemplate jdbc) {
        long workshop = jdbc.queryForObject("INSERT INTO talleres(nombre) VALUES('Synthetic legacy blank identity') RETURNING id", Long.class);
        long user = jdbc.queryForObject("""
                INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version)
                VALUES('Synthetic legacy owner','legacy-blank-owner@synthetic.invalid','synthetic-hash','ADMIN',?,true,true,0) RETURNING id
                """, Long.class, workshop);
        long subscription = jdbc.queryForObject("INSERT INTO suscripciones(taller_id,plan,estado) VALUES(?,'FREE','ACTIVA') RETURNING id", Long.class, workshop);
        long link = jdbc.queryForObject("""
                INSERT INTO subscription_provider_links(suscripcion_id,provider,external_subscription_id,
                  external_reference,idempotency_key,status,is_current,created_at,updated_at)
                VALUES(?,'MERCADO_PAGO',' ','legacy-blank-ref','legacy-blank-key','pending',true,now(),now()) RETURNING id
                """, Long.class, subscription);
        return new PaidActor(workshop, user, subscription, link);
    }

    private static PaidActor legacyBlankActor(JdbcTemplate jdbc) {
        return jdbc.queryForObject("""
                SELECT s.taller_id,u.id AS user_id,s.id AS subscription_id,l.id AS link_id
                FROM subscription_provider_links l JOIN suscripciones s ON s.id=l.suscripcion_id
                  JOIN users u ON u.taller_id=s.taller_id AND u.role='ADMIN' WHERE l.external_reference='legacy-blank-ref'
                """, (row, ignored) -> new PaidActor(row.getLong("taller_id"), row.getLong("user_id"),
                row.getLong("subscription_id"), row.getLong("link_id")));
    }

    @Test void approvedEvidenceFreezesItsFirstIdentityAndRejectsDuplicateActualPayments() {
        for (Database db : CURRENT) withRollback(db, jdbc -> {
            PaidActor actor = paidActor(jdbc, true);
            long payment = approvedPayment(jdbc, actor, "first-invoice", "first-actual");
            for (String mutation : List.of(
                    "provider='OTHER'", "external_authorized_payment_id='rewritten'",
                    "external_payment_id='rewritten'", "external_payment_id=NULL",
                    "approved_at=approved_at+INTERVAL '1 second'", "approved_at=NULL,provider_link_id=NULL",
                    "provider_link_id=provider_link_id+1", "id=id+1000000")) {
                reject(jdbc, "23514", "UPDATE subscription_payments SET " + mutation + " WHERE id=?", payment);
            }
            reject(jdbc, "P0033", "UPDATE subscription_payments SET suscripcion_id=suscripcion_id+1 WHERE id=?", payment);
            reject(jdbc, "23505", """
                    INSERT INTO subscription_payments(suscripcion_id,provider,external_authorized_payment_id,
                      external_payment_id,amount,currency,created_at,updated_at,provider_link_id,approved_at)
                    VALUES(?,'MERCADOPAGO','second-invoice','first-actual',10000,'ARS',now(),now(),?,now())
                    """, actor.subscription(), actor.link());
            assertThat(jdbc.queryForObject("SELECT approved_at FROM subscription_payments WHERE id=?",
                    java.time.OffsetDateTime.class, payment).toInstant())
                    .isEqualTo(java.time.Instant.parse("2026-01-31T00:00:00Z"));
        });
    }

    @Test void paidPairsRequireFiniteCurrentSameSubscriptionAndProviderBindings() {
        for (Database db : CURRENT) withRollback(db, jdbc -> {
            PaidActor actor = paidActor(jdbc, true), other = paidActor(jdbc, true);
            reject(jdbc, "23514", "UPDATE suscripciones SET pro_paid_through=now() WHERE id=?", actor.subscription());
            reject(jdbc, "23514", "UPDATE suscripciones SET pro_paid_provider_link_id=? WHERE id=?", actor.link(), actor.subscription());
            reject(jdbc, "23514", "UPDATE suscripciones SET pro_paid_provider_link_id=?,pro_paid_through='infinity' WHERE id=?", actor.link(), actor.subscription());
            reject(jdbc, "23514", "UPDATE suscripciones SET pro_paid_provider_link_id=?,pro_paid_through=now() WHERE id=?", other.link(), actor.subscription());
            reject(jdbc, "23514", """
                    INSERT INTO subscription_payments(suscripcion_id,provider,external_authorized_payment_id,
                      external_payment_id,amount,currency,created_at,updated_at,provider_link_id,approved_at)
                    VALUES(?,'OTHER','wrong-provider','wrong-provider-actual',1,'ARS',now(),now(),?,now())
                    """, actor.subscription(), actor.link());
            reject(jdbc, "23514", """
                    INSERT INTO subscription_payments(suscripcion_id,provider,external_authorized_payment_id,
                      amount,currency,created_at,updated_at,provider_link_id,approved_at)
                    VALUES(?,'MERCADOPAGO','no-actual',1,'ARS',now(),now(),?,now())
                    """, actor.subscription(), actor.link());
            for (String mutation : List.of("id=id+1000000", "provider='OTHER'",
                    "external_reference='rewritten'", "idempotency_key='rewritten'", "external_subscription_id='rewritten'",
                    "external_subscription_id=NULL", "external_subscription_id=' '"))
                reject(jdbc, "23514", "UPDATE subscription_provider_links SET " + mutation + " WHERE id=?", actor.link());
            reject(jdbc, "P0033", "UPDATE subscription_provider_links SET suscripcion_id=suscripcion_id+1 WHERE id=?", actor.link());
            jdbc.update("UPDATE subscription_provider_links SET is_current=false WHERE id=?", actor.link());
            reject(jdbc, "23514", "UPDATE suscripciones SET pro_paid_provider_link_id=?,pro_paid_through=now() WHERE id=?", actor.link(), actor.subscription());
        });
    }

    @Test void confirmedManualCancellationKeepsItsMarkerAndAllowsFirstLateEvidenceOnCurrentOpenLink() {
        for (Database db : CURRENT) withRollback(db, jdbc -> {
            PaidActor actor = paidActor(jdbc, true);
            jdbc.update("UPDATE subscription_provider_links SET status='cancelled',cancellation_confirmed_at=TIMESTAMPTZ '2026-01-30 00:00:00Z' WHERE id=?", actor.link());
            approvedPayment(jdbc, actor, "late-first-invoice", "late-first-actual");
            jdbc.update("UPDATE suscripciones SET pro_paid_through=TIMESTAMPTZ '2026-02-28 00:00:00Z',pro_paid_provider_link_id=? WHERE id=?", actor.link(), actor.subscription());
            for (String mutation : List.of("cancellation_confirmed_at=NULL", "cancellation_confirmed_at=now()"))
                reject(jdbc, "23514", "UPDATE subscription_provider_links SET " + mutation + " WHERE id=?", actor.link());
            String before = jdbc.queryForObject("SELECT cancellation_confirmed_at::text FROM subscription_provider_links WHERE id=?", String.class, actor.link());
            jdbc.update("UPDATE suscripciones SET pro_paid_through=NULL,pro_paid_provider_link_id=NULL WHERE id=?", actor.subscription());
            assertThat(jdbc.queryForObject("SELECT cancellation_confirmed_at::text FROM subscription_provider_links WHERE id=?", String.class, actor.link())).isEqualTo(before);
        });
    }

    @Test void restrictionRetainsPaidMetadataAndPreservesTrustedFirstProviderAcknowledgement() {
        for (Database db : CURRENT) withRollback(db, jdbc -> {
            PaidActor actor = paidActor(jdbc, false);
            long payment = approvedPayment(jdbc, actor, "closed-first-invoice", "closed-first-actual");
            jdbc.update("UPDATE suscripciones SET pro_paid_through=TIMESTAMPTZ '2026-02-28 00:00:00Z',pro_paid_provider_link_id=? WHERE id=?", actor.link(), actor.subscription());
            java.util.UUID reference = restrict(jdbc, actor);
            reject(jdbc, "P0033", "UPDATE suscripciones SET pro_paid_through=NULL,pro_paid_provider_link_id=NULL WHERE id=?", actor.subscription());
            reject(jdbc, "P0033", "UPDATE subscription_payments SET provider_link_id=NULL,approved_at=NULL WHERE id=?", payment);
            reject(jdbc, "P0033", "UPDATE subscription_provider_links SET cancellation_confirmed_at=now() WHERE id=?", actor.link());
            jdbc.update("""
                    INSERT INTO subscription_payments(suscripcion_id,provider,external_authorized_payment_id,
                      external_payment_id,amount,currency,created_at,updated_at)
                    VALUES(?,'MERCADOPAGO','closed-observation','closed-observation-actual',1,'ARS',now(),now())
                    """, actor.subscription());
            reject(jdbc, "P0033", """
                    INSERT INTO subscription_payments(suscripcion_id,provider,external_authorized_payment_id,
                      external_payment_id,amount,currency,created_at,updated_at,provider_link_id,approved_at)
                    VALUES(?,'MERCADOPAGO','closed-paid','closed-paid-actual',1,'ARS',now(),now(),?,now())
                    """, actor.subscription(), actor.link());
            jdbc.update("UPDATE subscription_provider_links SET external_subscription_id='trusted-late-ack',status='cancelled',updated_at=now() WHERE id=?", actor.link());
            assertThat(jdbc.queryForObject("SELECT external_subscription_id FROM subscription_provider_links WHERE id=?", String.class, actor.link())).isEqualTo("trusted-late-ack");
            String billing = billingRows(jdbc, actor);
            new com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureGate(jdbc).lockExclusive(actor.workshop());
            assertThat(jdbc.queryForObject("SELECT public.cuenta_cierre_suprimir_perfil_v38(?,?,?)->>'status'", String.class,
                    java.util.UUID.randomUUID(), actor.workshop(), reference)).isEqualTo("SUPPRESSED");
            assertThat(billingRows(jdbc, actor)).isEqualTo(billing);
        });
    }

    private static PaidActor paidActor(JdbcTemplate jdbc, boolean externalIdentity) {
        String mark = java.util.UUID.randomUUID().toString();
        long workshop = jdbc.queryForObject("INSERT INTO talleres(nombre) VALUES('Synthetic paid workshop') RETURNING id", Long.class);
        long user = jdbc.queryForObject("""
                INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version)
                VALUES('Synthetic paid owner',?,'synthetic-hash','ADMIN',?,true,true,0) RETURNING id
                """, Long.class, mark + "@synthetic.invalid", workshop);
        long subscription = jdbc.queryForObject("INSERT INTO suscripciones(taller_id,plan,estado) VALUES(?,'PRO','ACTIVA') RETURNING id", Long.class, workshop);
        long link = jdbc.queryForObject("""
                INSERT INTO subscription_provider_links(suscripcion_id,provider,external_subscription_id,
                  external_reference,idempotency_key,status,is_current,created_at,updated_at)
                VALUES(?,'MERCADOPAGO',?,?,?,'authorized',true,now(),now()) RETURNING id
                """, Long.class, subscription, externalIdentity ? mark : null, "ref-" + mark, "key-" + mark);
        return new PaidActor(workshop, user, subscription, link);
    }

    private static long approvedPayment(JdbcTemplate jdbc, PaidActor actor, String invoice, String actual) {
        return jdbc.queryForObject("""
                INSERT INTO subscription_payments(suscripcion_id,provider,external_authorized_payment_id,
                  external_payment_id,amount,currency,created_at,updated_at,provider_link_id,approved_at)
                VALUES(?,'MERCADOPAGO',?,?,10000,'ARS',now(),now(),?,TIMESTAMPTZ '2026-01-31 00:00:00Z') RETURNING id
                """, Long.class, actor.subscription(), invoice, actual, actor.link());
    }

    private static java.util.UUID restrict(JdbcTemplate jdbc, PaidActor actor) {
        var reference = java.util.UUID.randomUUID();
        new com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureGate(jdbc).lockExclusive(actor.workshop());
        var confirmed = jdbc.queryForObject("SELECT clock_timestamp()-INTERVAL '8 days'", java.time.OffsetDateTime.class);
        jdbc.update("UPDATE users SET token_version=token_version+1 WHERE id=?", actor.user());
        jdbc.update("""
                INSERT INTO cuenta_cierres(referencia,taller_id,titular_id,generacion,estado,politica,confirmado_en,reversible_hasta,eliminacion_prevista_en)
                VALUES(?,?,?,1,'RESTRINGIDO','ordenfix-cierre/1',?,?,?)
                """, reference, actor.workshop(), actor.user(), confirmed, confirmed.plusDays(7), confirmed.plusDays(37));
        jdbc.update("""
                UPDATE talleres SET cierre_estado='RESTRINGIDO',cierre_version=1,cierre_referencia=?,
                  cierre_confirmado_en=?,cierre_reversible_hasta=?,cierre_eliminacion_prevista_en=? WHERE id=?
                """, reference, confirmed, confirmed.plusDays(7), confirmed.plusDays(37), actor.workshop());
        return reference;
    }

    private static String billingRows(JdbcTemplate jdbc, PaidActor actor) {
        return jdbc.queryForObject("""
                SELECT jsonb_build_array((SELECT to_jsonb(s) FROM suscripciones s WHERE id=?),
                  (SELECT to_jsonb(l) FROM subscription_provider_links l WHERE id=?),
                  (SELECT jsonb_agg(to_jsonb(p) ORDER BY id) FROM subscription_payments p WHERE suscripcion_id=?))::text
                """, String.class, actor.subscription(), actor.link(), actor.subscription());
    }

    private static void withRollback(Database db, java.util.function.Consumer<JdbcTemplate> action) {
        new TransactionTemplate(new DataSourceTransactionManager(db.source())).executeWithoutResult(status -> {
            action.accept(db.jdbc()); status.setRollbackOnly();
        });
    }

    private static void reject(JdbcTemplate jdbc, String state, String sql, Object... parameters) {
        var nested = new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
        nested.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_NESTED);
        assertThatThrownBy(() -> nested.executeWithoutResult(status -> jdbc.update(sql, parameters)))
                .satisfies(failure -> {
                    Throwable cause = failure;
                    while (cause != null && !(cause instanceof java.sql.SQLException)) cause = cause.getCause();
                    assertThat(cause).isInstanceOf(java.sql.SQLException.class);
                    assertThat(((java.sql.SQLException) cause).getSQLState()).isEqualTo(state);
                });
    }

    private record PaidActor(long workshop, long user, long subscription, long link) { }

    private static void rollbackMutation(Database db, String mutation) {
        new TransactionTemplate(new DataSourceTransactionManager(db.source())).executeWithoutResult(status -> {
            db.jdbc().execute(mutation);
            assertSchemaDrift(() -> new LegalV29AcceptanceSchemaVerifier(db.jdbc(), "public").verify());
            assertSchemaDrift(() -> LegalV38ProfileErasureSchema.require(db.jdbc()));
            assertSchemaDrift(() -> LegalV37OperationalDeletionSchema.require(db.jdbc()));
            if (!mutation.startsWith("ALTER TABLE equipos") && !mutation.startsWith("ALTER TABLE cobros")
                    && !mutation.startsWith("ALTER TABLE cuenta_perfil_bajas"))
                assertSchemaDrift(() -> LegalPrivatePhotoSchema.requireDeletionReceipts(db.jdbc()));
            status.setRollbackOnly();
        });
    }

    private static void assertNoEventPrivileges(JdbcTemplate jdbc) {
        for (String[] column : List.of(new String[]{"suscripciones","pro_paid_through"},
                new String[]{"suscripciones","pro_paid_provider_link_id"},
                new String[]{"subscription_payments","provider_link_id"},
                new String[]{"subscription_payments","approved_at"},
                new String[]{"subscription_provider_links","cancellation_confirmed_at"})) {
            for (String privilege : List.of("SELECT", "INSERT", "UPDATE", "REFERENCES"))
                assertThat(jdbc.queryForObject("SELECT has_column_privilege(current_user,?,?,?)", Boolean.class,
                        "public." + column[0], column[1], privilege)).isFalse();
        }
        for (String function : List.of("suscripcion_paid_metadata_guard_v43", "subscription_payment_paid_anchor_guard_v43",
                "subscription_provider_terminal_guard_v43"))
            assertThat(jdbc.queryForObject("SELECT has_function_privilege(current_user,?,'EXECUTE')", Boolean.class,
                    "public." + function + "()")).isFalse();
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

    private static void seedLegacyPayment(JdbcTemplate jdbc) {
        long workshop = jdbc.queryForObject("INSERT INTO talleres(nombre) VALUES('Synthetic legacy subscription') RETURNING id", Long.class);
        long subscription = jdbc.queryForObject("INSERT INTO suscripciones(taller_id,plan,estado) VALUES(?,'PRO','ACTIVA') RETURNING id", Long.class, workshop);
        jdbc.update("INSERT INTO subscription_payments(suscripcion_id,provider,external_authorized_payment_id,external_payment_id,amount,currency,payment_status,created_at,updated_at) VALUES(?,'MERCADOPAGO','legacy-invoice','legacy-payment',10000,'ARS','approved',TIMESTAMPTZ '2026-01-01 00:00:00Z',TIMESTAMPTZ '2026-01-01 00:00:00Z')", subscription);
        seedLegacyBlank(jdbc);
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
    /** Explicit owned-loopback measurement entry; no application, scheduler, Docker or provider starts. */
    public static void main(String[] args) throws Exception {
        if (args.length != 6 || !args[1].matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/[a-z0-9_]+"))
            throw new IllegalArgumentException("owned loopback fixture arguments required");
        var source = new DriverManagerDataSource(args[1], args[2], args[3]);
        var jdbc = new JdbcTemplate(source);
        if ("legacy-blank-guard".equals(args[0])) {
            Flyway.configure().dataSource(source).locations("classpath:db/migration").target("42").load().migrate();
            PaidActor actor = seedLegacyBlank(jdbc);
            Flyway.configure().dataSource(source).locations("classpath:db/migration").target("43").load().migrate();
            assertThat(jdbc.queryForObject("SELECT checksum FROM flyway_schema_history WHERE version='43'", Integer.class))
                    .isEqualTo(LegalV43PaidSubscriptionSchema.FLYWAY_CHECKSUM);
            System.out.println("V43_LEGACY_BLANK_HISTORY=" + jdbc.queryForObject(
                    "SELECT jsonb_agg(to_jsonb(h) ORDER BY installed_rank)::text FROM public.flyway_schema_history h", String.class));
            System.out.println("V43_LEGACY_BLANK_SETUP_COMPLETE genuineFlyway42_to43 checksum=" + LegalV43PaidSubscriptionSchema.FLYWAY_CHECKSUM);
            assertUnchangedLegacyBlankObservation(jdbc, actor);
            System.out.println("V43_LEGACY_BLANK_OBSERVATION_ALLOWED");
            return;
        }
        if ("migrate-clean".equals(args[0])) {
            Flyway.configure().dataSource(source).locations("classpath:db/migration").target("43").load().migrate();
        } else if ("migrate-upgrade".equals(args[0])) {
            Flyway.configure().dataSource(source).locations("classpath:db/migration").target("42").load().migrate();
            seedLegacyPayment(jdbc);
            Flyway.configure().dataSource(source).locations("classpath:db/migration").target("43").load().migrate();
        } else if (!"capture".equals(args[0])) {
            throw new IllegalArgumentException("unsupported measurement operation");
        }
        System.setProperty("ordenfix.v43.measurement-dir", args[5]);
        recordRawProfile(jdbc, args[4]);
    }

    private static void recordRawProfile(JdbcTemplate jdbc, String label) throws Exception {
        String output = System.getProperty("ordenfix.v43.measurement-dir");
        if (output == null) return;
        var directory = java.nio.file.Path.of(output).resolve(label);
        java.nio.file.Files.createDirectories(directory);
        var metadataSql = LegalV43PaidSubscriptionSchema.class.getDeclaredField("SQL");
        metadataSql.setAccessible(true);
        java.nio.file.Files.writeString(directory.resolve("metadata.sql"), (String) metadataSql.get(null));
        java.nio.file.Files.writeString(directory.resolve("metadata.json"), LegalV43PaidSubscriptionSchema.rawSnapshot(jdbc));
        java.nio.file.Files.writeString(directory.resolve("metadata.sha256"), LegalV43PaidSubscriptionSchema.snapshot(jdbc));
        var registration = new RecordingJdbcTemplate(jdbc.getDataSource(), directory.resolve("registration"));
        var fingerprint = LegalRegistrationSchemaVerifier.class.getDeclaredMethod("catalogFingerprint");
        fingerprint.setAccessible(true);
        java.nio.file.Files.writeString(directory.resolve("registration.txt"), fingerprint.invoke(new LegalRegistrationSchemaVerifier(registration, "public")).toString());
        var profileJdbc = new RecordingJdbcTemplate(jdbc.getDataSource(), directory.resolve("erasure-catalogs"));
        java.nio.file.Files.writeString(directory.resolve("erasure-profile.txt"), LegalV38ProfileErasureSchema.profileSnapshot(profileJdbc).toString());
        for (var entry : java.util.Map.of("v33", LegalV33ClosureSchema.class, "v34", LegalV34ClosureSchema.class,
                "v35", LegalV35PhotoDeletionSchema.class, "v37", LegalV37OperationalDeletionSchema.class,
                "v38", LegalV38ProfileErasureSchema.class, "photos", LegalPrivatePhotoSchema.class).entrySet()) {
            var sql = entry.getValue().getDeclaredField("SQL"); sql.setAccessible(true);
            String statement = (String) sql.get(null);
            java.nio.file.Files.writeString(directory.resolve(entry.getKey()+".sql"), statement);
            java.nio.file.Files.writeString(directory.resolve(entry.getKey()+".json"), jdbc.queryForObject(statement, String.class));
        }
        var sql = com.leonardorozza.mvgrreparacionesbackend.cuenta.recovery.RecoveryReadSchemaPreflight.class.getDeclaredField("SQL");
        sql.setAccessible(true);
        String recoverySql = (String) sql.get(null);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
        tx.setReadOnly(true); tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        tx.executeWithoutResult(status -> {
            jdbc.execute("SET LOCAL search_path=pg_catalog,public,pg_temp; SET LOCAL row_security=off; SET LOCAL TimeZone='UTC'; SET LOCAL DateStyle='ISO, YMD'; SET LOCAL IntervalStyle='postgres'; SET LOCAL bytea_output='hex'; SET LOCAL extra_float_digits=3");
            try {
                java.nio.file.Files.writeString(directory.resolve("recovery.sql"), recoverySql);
                java.nio.file.Files.writeString(directory.resolve("recovery.json"), jdbc.queryForObject(recoverySql, String.class));
                java.nio.file.Files.writeString(directory.resolve("recovery.sha256"), com.leonardorozza.mvgrreparacionesbackend.cuenta.recovery.RecoveryReadSchemaPreflight.fingerprint(jdbc));
            } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
        });
        java.nio.file.Files.writeString(directory.resolve("database.json"), jdbc.queryForObject("SELECT jsonb_build_object('server_version',version(),'datcollate',datcollate,'datctype',datctype,'history',(SELECT jsonb_agg(to_jsonb(history) ORDER BY installed_rank) FROM public.flyway_schema_history history))::text FROM pg_database WHERE datname=current_database()", String.class));
    }

    private static final class RecordingJdbcTemplate extends JdbcTemplate {
        private final java.nio.file.Path directory;
        private int count;
        RecordingJdbcTemplate(DataSource source, java.nio.file.Path directory) throws java.io.IOException {
            super(source); this.directory=directory; java.nio.file.Files.createDirectories(directory);
        }
        @Override public <T> List<T> queryForList(String sql, Class<T> type, Object... arguments) {
            List<T> rows = super.queryForList(sql, type, arguments);
            String name = String.format(java.util.Locale.ROOT, "%02d", count++);
            try {
                java.nio.file.Files.writeString(directory.resolve(name+".sql"), sql);
                java.nio.file.Files.writeString(directory.resolve(name+".parameters.txt"), java.util.Arrays.toString(arguments));
                try (var stream = new java.io.DataOutputStream(java.nio.file.Files.newOutputStream(directory.resolve(name+".rows")))) {
                    for (T row : rows) { byte[] bytes=row.toString().getBytes(StandardCharsets.UTF_8); stream.writeInt(bytes.length); stream.write(bytes); }
                }
            } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
            return rows;
        }
    }

}
