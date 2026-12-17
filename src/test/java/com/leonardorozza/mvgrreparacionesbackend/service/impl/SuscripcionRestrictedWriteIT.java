package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.consent.ClientEvidence;
import com.leonardorozza.mvgrreparacionesbackend.consent.ConsentService;
import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.*;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.TallerRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.RegisterRequestDto;
import com.leonardorozza.mvgrreparacionesbackend.support.RestrictedSubscriptionRole;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.flywaydb.core.Flyway;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * New subscriptions must not name the protected paid columns when they are NULL, while the legitimate
 * paid update/clear path keeps writing them. Real PostgreSQL ACLs: the restricted role has fixed
 * ordinary-column SELECT/INSERT/UPDATE grants only.
 */
@Testcontainers
class SuscripcionRestrictedWriteIT {
    private static final String ROLE = "subscription_restricted_app";
    private static final String ROLE_PASSWORD = "subscription-restricted-fixture";
    private static final Instant NOW = Instant.parse("2026-09-12T14:00:00Z");
    private static final List<String> SQL = new CopyOnWriteArrayList<>();

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("ordenfix_subscription_write").withUsername("ordenfix").withPassword("ordenfix");

    private static JdbcTemplate owner;
    private static AnnotationConfigApplicationContext restricted;
    private static AnnotationConfigApplicationContext authorized;

    @BeforeAll
    static void start() {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").load().migrate();
        owner = new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        owner.execute("CREATE ROLE " + ROLE + " LOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD '" + ROLE_PASSWORD + "'");
        owner.execute("GRANT CONNECT ON DATABASE " + POSTGRES.getDatabaseName() + " TO " + ROLE);
        owner.execute("GRANT USAGE ON SCHEMA public TO " + ROLE);
        owner.execute("GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE users,talleres,auth_tokens TO " + ROLE);
        owner.execute("GRANT USAGE, SELECT ON SEQUENCE users_id_seq,talleres_id_seq,suscripciones_id_seq,auth_tokens_id_seq TO " + ROLE);
        RestrictedSubscriptionRole.grant(owner, ROLE);
        restricted = open(ROLE, ROLE_PASSWORD);
        authorized = open(POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    @AfterAll
    static void stop() {
        if (restricted != null) restricted.close();
        if (authorized != null) authorized.close();
    }

    @BeforeEach
    void clearSql() { SQL.clear(); }

    @Test
    void registrationInsertsTheSubscriptionWithoutNamingNullProtectedPaidColumns() {
        String email = UUID.randomUUID() + "@subscription.test";

        var identity = restricted.getBean(LegacyRegistrationAccountWriter.class).create(
                new RegisterRequestDto("Taller restringido", "+5491100000000", "Admin", email, "writer-password-123"), com.leonardorozza.mvgrreparacionesbackend.consent.ClientEvidence.NONE);

        Map<String, Object> row = owner.queryForMap("""
                SELECT plan, estado, fecha_inicio, fecha_fin_trial, reparaciones_mes, consumo_mes,
                       pro_paid_through, pro_paid_provider_link_id, mp_preapproval_id
                  FROM suscripciones WHERE taller_id = ?""", identity.tallerId());
        assertThat(row.get("plan")).isEqualTo("FREE");
        assertThat(row.get("estado")).isEqualTo("TRIAL");
        assertThat(row.get("fecha_inicio").toString()).isEqualTo("2026-09-12");
        assertThat(row.get("fecha_fin_trial").toString()).isEqualTo("2026-09-26");
        assertThat(((Number) row.get("reparaciones_mes")).intValue()).isZero();
        assertThat(row.get("pro_paid_through")).isNull();
        assertThat(row.get("pro_paid_provider_link_id")).isNull();
        assertThat(row.get("consumo_mes")).isNull();
        assertThat(SQL).filteredOn(sql -> sql.toLowerCase().startsWith("insert into suscripciones")).singleElement()
                .satisfies(sql -> assertThat(sql).doesNotContain("pro_paid_through", "pro_paid_provider_link_id")
                        .contains("plan", "estado", "taller_id", "reparaciones_mes"));
    }

    @Test
    void paidMetadataUpdateAndNullClearStillWriteTheProtectedColumns() {
        String email = UUID.randomUUID() + "@subscription.test";
        var identity = authorized.getBean(LegacyRegistrationAccountWriter.class).create(
                new RegisterRequestDto("Taller autorizado", "+5491100000001", "Admin", email, "writer-password-123"), com.leonardorozza.mvgrreparacionesbackend.consent.ClientEvidence.NONE);
        long subscription = Objects.requireNonNull(owner.queryForObject(
                "SELECT id FROM suscripciones WHERE taller_id = ?", Long.class, identity.tallerId()));
        long link = Objects.requireNonNull(owner.queryForObject("""
                INSERT INTO subscription_provider_links(suscripcion_id,provider,external_reference,idempotency_key,is_current,created_at,updated_at)
                VALUES (?,'MERCADOPAGO',?,?,true,now(),now()) RETURNING id
                """, Long.class, subscription, "ref-" + subscription, "idem-" + subscription));
        var transactions = new TransactionTemplate(authorized.getBean(PlatformTransactionManager.class));
        var factory = authorized.getBean(EntityManagerFactory.class);
        EntityManager manager = SharedEntityManagerCreator.createSharedEntityManager(factory);
        Instant paidThrough = NOW.plusSeconds(86_400L * 30);
        SQL.clear();

        transactions.executeWithoutResult(status -> {
            Suscripcion current = manager.find(Suscripcion.class, subscription);
            current.setProPaidThrough(paidThrough);
            current.setProPaidProviderLink(manager.getReference(SubscriptionProviderLink.class, link));
        });
        assertThat(owner.queryForObject("SELECT pro_paid_through FROM suscripciones WHERE id = ?", Timestamp.class, subscription).toInstant())
                .isEqualTo(paidThrough);
        assertThat(owner.queryForObject("SELECT pro_paid_provider_link_id FROM suscripciones WHERE id = ?", Long.class, subscription)).isEqualTo(link);
        assertThat(SQL).filteredOn(sql -> sql.toLowerCase().startsWith("update suscripciones")).singleElement()
                .satisfies(sql -> assertThat(sql).contains("pro_paid_through", "pro_paid_provider_link_id"));

        SQL.clear();
        transactions.executeWithoutResult(status -> {
            Suscripcion current = manager.find(Suscripcion.class, subscription);
            current.setProPaidThrough(null);
            current.setProPaidProviderLink(null);
        });
        assertThat(owner.queryForObject("SELECT pro_paid_through FROM suscripciones WHERE id = ?", Timestamp.class, subscription)).isNull();
        assertThat(owner.queryForObject("SELECT pro_paid_provider_link_id FROM suscripciones WHERE id = ?", Long.class, subscription)).isNull();
        assertThat(SQL).filteredOn(sql -> sql.toLowerCase().startsWith("update suscripciones")).singleElement()
                .satisfies(sql -> assertThat(sql).contains("pro_paid_through", "pro_paid_provider_link_id"));
    }

    private static AnnotationConfigApplicationContext open(String user, String password) {
        var context = new AnnotationConfigApplicationContext();
        TestPropertyValues.of(Map.of(PRODUCTION_KEY, productionKeyValue(),
                "spring.datasource.url", POSTGRES.getJdbcUrl(), "spring.datasource.username", user,
                "spring.datasource.password", password, "spring.datasource.driver-class-name", "org.postgresql.Driver",
                "spring.jpa.hibernate.ddl-auto", "validate", "spring.jpa.open-in-view", "false",
                "spring.jpa.properties.hibernate.session_factory.statement_inspector", Recorder.class.getName())).applyTo(context);
        context.register(Configuration.class);
        context.refresh();
        return context;
    }

    private static final String PRODUCTION_KEY = "spring.jpa.properties.hibernate.jdbc.use_get_generated_keys";

    /** The shipped setting is read from the real application.properties, so removing it fails this test. */
    private static String productionKeyValue() {
        try {
            var properties = new java.util.Properties();
            try (var in = java.nio.file.Files.newBufferedReader(java.nio.file.Path.of("src/main/resources/application.properties"))) {
                properties.load(in);
            }
            return Objects.requireNonNull(properties.getProperty(PRODUCTION_KEY), PRODUCTION_KEY);
        } catch (java.io.IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    /** Records every SQL statement Hibernate prepares so the exact column lists can be asserted. */
    public static final class Recorder implements StatementInspector {
        @Override public String inspect(String sql) { SQL.add(sql); return sql; }
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @ImportAutoConfiguration({DataSourceAutoConfiguration.class, JdbcTemplateAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class, TransactionAutoConfiguration.class})
    static class Configuration {
        @Bean static PersistenceManagedTypes managedTypes() {
            return PersistenceManagedTypes.of(User.class.getName(), Taller.class.getName(), Suscripcion.class.getName(),
                    SubscriptionProviderLink.class.getName(), AuthToken.class.getName());
        }
        @Bean UserRepository users(EntityManagerFactory factory) { return repository(factory, UserRepository.class); }
        @Bean TallerRepository workshops(EntityManagerFactory factory) { return repository(factory, TallerRepository.class); }
        @Bean SuscripcionRepository subscriptions(EntityManagerFactory factory) { return repository(factory, SuscripcionRepository.class); }
        private static <T> T repository(EntityManagerFactory factory, Class<T> type) {
            return new JpaRepositoryFactory(SharedEntityManagerCreator.createSharedEntityManager(factory)).getRepository(type);
        }
        @Bean PasswordEncoder encoder() { return new BCryptPasswordEncoder(); }
        @Bean Clock clock() { return Clock.fixed(NOW, ZoneOffset.UTC); }
        @Bean LegacyRegistrationAccountWriter writer(TallerRepository workshops, SuscripcionRepository subscriptions,
                UserRepository users, PasswordEncoder encoder, Clock clock) {
            return new LegacyRegistrationAccountWriter(workshops, subscriptions, users, encoder, org.mockito.Mockito.mock(ConsentService.class), new com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar(clock, "America/Argentina/Buenos_Aires", java.time.ZoneOffset.UTC), 14);
        }
    }
}
