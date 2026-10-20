package com.leonardorozza.mvgrreparacionesbackend.legal.manifest.persistence;

import com.leonardorozza.mvgrreparacionesbackend.legal.manifest.core.LegalManifestIssueCode;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Opt-in local PostgreSQL only. The fixture owner supplies an exclusively owned, empty V44 database. */
@EnabledIfSystemProperty(named = "ordenfix.mail.guard.postgres.fixture", matches = ".+")
@Timeout(120)
class LegalV44CompatibilityIT {
    private static JdbcTemplate jdbc;
    private static DriverManagerDataSource source;
    private static TransactionTemplate transaction;
    private static LegalV38ProfileErasureSchema.Profile priorProfile;

    @BeforeAll
    static void migrateOwnDatabase() throws Exception {
        Path fixture = Path.of(System.getProperty("ordenfix.mail.guard.postgres.fixture")).toRealPath();
        if (!fixture.toString().startsWith("/private/tmp/ordenfix-mail-guardrails-pg.")
                || !fixture.getFileName().toString().equals("jdbc.properties")) {
            throw new IllegalArgumentException("An explicitly isolated mail-guardrail fixture is required.");
        }
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(fixture)) { properties.load(input); }
        String url = properties.getProperty("jdbc.url");
        if (url == null || !url.startsWith("jdbc:postgresql://")) {
            throw new IllegalArgumentException("A local PostgreSQL fixture is required.");
        }
        URI address = URI.create(url.substring("jdbc:".length()));
        if (!("127.0.0.1".equals(address.getHost()) || "localhost".equals(address.getHost()))
                || address.getPort() <= 0 || address.getUserInfo() != null || address.getFragment() != null
                || !"/mail_guardrails_v44_compat".equals(address.getPath())) {
            throw new IllegalArgumentException("The fixture must name an explicit loopback PostgreSQL server.");
        }
        String username = properties.getProperty("jdbc.username");
        String password = properties.getProperty("jdbc.password");
        source = new DriverManagerDataSource(url, username, password);
        jdbc = new JdbcTemplate(source);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
        transaction.setTimeout(10);
        assertThat(jdbc.queryForObject("SELECT to_regclass('public.flyway_schema_history') IS NULL", Boolean.class))
                .as("The V44 compatibility fixture must start as its own empty database").isTrue();

        Flyway.configure().dataSource(source).locations("classpath:db/migration").target("43").load().migrate();
        assertThatCode(() -> verifyConsumers(jdbc)).doesNotThrowAnyException();
        priorProfile = LegalV38ProfileErasureSchema.profileSnapshot(jdbc);
        assertThat(priorProfile).isEqualTo(LegalV38ProfileErasureSchema.MIGRATED_V43);
        Flyway.configure().dataSource(source).locations("classpath:db/migration").target("44").load().migrate();
    }

    @Test
    void additiveMigrationAccreditsCurrentConsumersWithoutRepinningHistoricalCatalogs() {
        assertThatCode(() -> verifyConsumers(jdbc)).doesNotThrowAnyException();
        assertThat(new LegalV29AcceptanceSchemaVerifier(jdbc, "public").workshopClosureSchemaVersion()).isEqualTo(44);
        assertThat(jdbc.queryForObject("SELECT checksum FROM flyway_schema_history WHERE version='44'", Integer.class))
                .isEqualTo(LegalV44EmailAdmissionSchema.FLYWAY_CHECKSUM);
        assertThat(LegalV38ProfileErasureSchema.profileSnapshot(jdbc)).isEqualTo(priorProfile);
    }

    @Test
    void invalidCounterAndDigestCannotBePersisted() {
        assertThatThrownBy(() -> jdbc.update("INSERT INTO email_send_daily_budget VALUES (DATE '2026-10-20',-1)"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO email_send_recipient_cooldown VALUES (?,clock_timestamp())", "not-a-digest"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ALTER TABLE email_send_daily_budget ADD COLUMN untrusted text",
            "ALTER TABLE email_send_daily_budget ALTER COLUMN attempt_count TYPE bigint",
            "ALTER TABLE email_send_daily_budget ALTER COLUMN attempt_count DROP NOT NULL",
            "ALTER TABLE email_send_daily_budget ALTER COLUMN attempt_count SET DEFAULT 0",
            "ALTER TABLE email_send_daily_budget DROP CONSTRAINT ck_email_send_daily_budget_attempt_count",
            "ALTER TABLE email_send_daily_budget DROP CONSTRAINT ck_email_send_daily_budget_attempt_count; ALTER TABLE email_send_daily_budget ADD CONSTRAINT ck_email_send_daily_budget_attempt_count CHECK(attempt_count>=-1)",
            "ALTER TABLE email_send_daily_budget ADD CONSTRAINT untrusted_check CHECK(attempt_count<1000)",
            "ALTER TABLE email_send_recipient_cooldown ALTER COLUMN recipient_digest TYPE text",
            "ALTER TABLE email_send_recipient_cooldown ALTER COLUMN last_attempt_at DROP NOT NULL",
            "ALTER TABLE email_send_recipient_cooldown ALTER COLUMN last_attempt_at TYPE timestamp without time zone",
            "ALTER TABLE email_send_recipient_cooldown DROP CONSTRAINT ck_email_send_recipient_digest",
            "CREATE INDEX untrusted_email_index ON email_send_daily_budget(attempt_count)",
            "ALTER TABLE email_send_daily_budget SET UNLOGGED",
            "ALTER TABLE email_send_daily_budget ENABLE ROW LEVEL SECURITY",
            "CREATE POLICY untrusted_email_policy ON email_send_daily_budget USING(true)",
            "CREATE TABLE untrusted_email_child() INHERITS(public.email_send_daily_budget)",
            "CREATE VIEW untrusted_email_view AS SELECT * FROM email_send_daily_budget",
            "GRANT SELECT ON email_send_daily_budget TO PUBLIC",
            "UPDATE flyway_schema_history SET checksum=checksum+1 WHERE version='44'",
            "UPDATE flyway_schema_history SET script='V44__unexpected.sql' WHERE version='44'",
            "UPDATE flyway_schema_history SET success=false WHERE version='44'",
            "DELETE FROM flyway_schema_history WHERE version='44'",
            "INSERT INTO flyway_schema_history(installed_rank,version,description,type,script,checksum,installed_by,execution_time,success) SELECT max(installed_rank)+1,'45','future','SQL','V45__future.sql',1,current_user,1,true FROM flyway_schema_history"
    })
    void changedShapeOrUnknownHistoryIsRejected(String mutation) {
        transaction.executeWithoutResult(status -> {
            jdbc.execute(mutation);
            assertThatThrownBy(() -> new LegalV29AcceptanceSchemaVerifier(jdbc, "public").verify())
                    .isInstanceOf(LegalEditorialOperationalException.class)
                    .satisfies(failure -> assertThat(((LegalEditorialOperationalException) failure).issue().code())
                            .isEqualTo(LegalManifestIssueCode.SCHEMA_DRIFT));
            status.setRollbackOnly();
        });
    }

    private static void verifyConsumers(JdbcTemplate candidate) {
        new LegalV27SchemaVerifier(candidate, "public").verify();
        new LegalV27ImportSchemaVerifier(candidate, "public").verify();
        new LegalEditorialSchemaVerifier(candidate, "public").verify();
        new LegalV28AggregateSchemaVerifier(candidate, "public").verify();
        new LegalV29AcceptanceSchemaVerifier(candidate, "public").verify();
        new LegalRegistrationSchemaVerifier(candidate, "public").verify();
        LegalPrivatePhotoSchema.requireDeletionReceipts(candidate);
        LegalV37OperationalDeletionSchema.require(candidate);
        LegalV38ProfileErasureSchema.require(candidate);
    }
}
