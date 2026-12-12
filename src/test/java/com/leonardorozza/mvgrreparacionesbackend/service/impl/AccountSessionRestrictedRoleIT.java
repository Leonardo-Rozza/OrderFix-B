package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;

import com.auth0.jwt.interfaces.DecodedJWT;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.*;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.AuthTokenRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.AuthResponseDto;
import com.leonardorozza.mvgrreparacionesbackend.support.EmailDeliveryTestFixtures;
import com.leonardorozza.mvgrreparacionesbackend.support.RestrictedSubscriptionRole;
import com.leonardorozza.mvgrreparacionesbackend.utils.jwt.JwtUtils;
import jakarta.persistence.EntityManagerFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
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
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Session and verification-token work under an application role that cannot read the protected paid subscription columns.
 * Real PostgreSQL, Flyway, JPA, BCrypt and JWT; the role has ordinary-column subscription grants only.
 */
@Testcontainers
class AccountSessionRestrictedRoleIT {
    private static final String ROLE = "session_restricted_app";
    private static final String ROLE_PASSWORD = "session-restricted-fixture";
    private static final String PASSWORD = "restricted-session-password-123";
    private static final String SECRET = "restricted-session-synthetic-jwt-secret-32-bytes";

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("ordenfix_session_restricted").withUsername("ordenfix").withPassword("ordenfix");

    private static JdbcTemplate owner;
    private static AnnotationConfigApplicationContext context;

    @BeforeAll
    static void start() {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").load().migrate();
        owner = new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        owner.execute("CREATE ROLE " + ROLE + " LOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD '" + ROLE_PASSWORD + "'");
        owner.execute("GRANT CONNECT ON DATABASE " + POSTGRES.getDatabaseName() + " TO " + ROLE);
        owner.execute("GRANT USAGE ON SCHEMA public TO " + ROLE);
        owner.execute("GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE users,talleres,auth_tokens TO " + ROLE);
        owner.execute("GRANT USAGE, SELECT ON SEQUENCE users_id_seq,talleres_id_seq,auth_tokens_id_seq TO " + ROLE);
        RestrictedSubscriptionRole.grant(owner, ROLE);
        context = new AnnotationConfigApplicationContext();
        TestPropertyValues.of(Map.of(
                "spring.datasource.url", POSTGRES.getJdbcUrl(), "spring.datasource.username", ROLE,
                "spring.datasource.password", ROLE_PASSWORD, "spring.datasource.driver-class-name", "org.postgresql.Driver",
                "spring.jpa.hibernate.ddl-auto", "validate", "spring.jpa.open-in-view", "false")).applyTo(context);
        context.register(Configuration.class);
        context.refresh();
    }

    @AfterAll
    static void stop() {
        if (context != null) context.close();
    }

    @Test
    void sessionIsIssuedWithoutReadingProtectedPaidSubscriptionColumns() {
        Seed seed = seed(true);

        AuthResponseDto session = policy().issueSession(seed.userId(), seed.workshopId(), PASSWORD);

        DecodedJWT token = context.getBean(JwtUtils.class).verifyToken(session.token());
        assertThat(session.email()).isEqualTo(seed.email());
        assertThat(token.getSubject()).isEqualTo(seed.email());
        assertThat(token.getClaim("tallerId").asLong()).isEqualTo(seed.workshopId());
        assertThat(token.getClaim("role").asString()).isEqualTo("ROLE_ADMIN");
    }

    @Test
    void closedOrMismatchedAccountsStillFailClosedUnderTheRestrictedRole() {
        Seed seed = seed(true);
        assertThatThrownBy(() -> policy().issueSession(seed.userId(), seed.workshopId() + 999, PASSWORD))
                .isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> policy().issueSession(seed.userId(), seed.workshopId(), "wrong-password-123"))
                .isInstanceOf(BadCredentialsException.class);
        owner.update("UPDATE talleres SET activo=false WHERE id=?", seed.workshopId());
        assertThatThrownBy(() -> policy().issueSession(seed.userId(), seed.workshopId(), PASSWORD))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void verificationTokenIsCommittedWithoutReadingProtectedPaidSubscriptionColumns() {
        Seed seed = seed(true);
        var issuer = context.getBean(AccountVerificationTokenIssuer.class);

        var delivery = issuer.issue(seed.userId(), seed.workshopId()).orElseThrow();
        var replacement = issuer.issue(seed.userId(), seed.workshopId()).orElseThrow();

        assertThat(delivery.recipient()).isEqualTo(seed.email());
        assertThat(delivery.displayName()).isEqualTo("Restricted actor");
        assertThat(replacement.rawToken()).isNotEqualTo(delivery.rawToken());
        assertThat(owner.queryForList("SELECT tipo, user_id FROM auth_tokens WHERE user_id = ?", seed.userId()))
                .singleElement().satisfies(row -> {
                    assertThat(row.get("tipo")).isEqualTo("VERIFICACION_EMAIL");
                    assertThat(((Number) row.get("user_id")).longValue()).isEqualTo(seed.userId());
                });
        assertThat(owner.queryForObject("SELECT token_hash FROM auth_tokens WHERE user_id = ?", String.class, seed.userId()))
                .isEqualTo(sha256(replacement.rawToken())).isNotEqualTo(replacement.rawToken());
    }

    @Test
    void verificationTokenStaysGenericForVerifiedInactiveOrMismatchedAccounts() {
        Seed verified = seed(true);
        owner.update("UPDATE users SET email_verificado = true WHERE id = ?", verified.userId());
        Seed inactive = seed(true);
        owner.update("UPDATE talleres SET activo = false WHERE id = ?", inactive.workshopId());
        Seed mismatch = seed(true);
        var issuer = context.getBean(AccountVerificationTokenIssuer.class);

        assertThat(issuer.issue(verified.userId(), verified.workshopId())).isEmpty();
        assertThat(issuer.issue(inactive.userId(), inactive.workshopId())).isEmpty();
        assertThat(issuer.issue(mismatch.userId(), mismatch.workshopId() + 999)).isEmpty();
        assertThat(owner.queryForObject("SELECT count(*) FROM auth_tokens WHERE user_id IN (?,?,?)", Long.class,
                verified.userId(), inactive.userId(), mismatch.userId())).isZero();
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    private static AccountSessionPolicy policy() { return context.getBean(AccountSessionPolicy.class); }

    private static Seed seed(boolean subscription) {
        String marker = UUID.randomUUID().toString();
        long workshop = Objects.requireNonNull(owner.queryForObject(
                "INSERT INTO talleres(nombre,activo) VALUES (?,true) RETURNING id", Long.class, "Restricted " + marker));
        if (subscription) owner.update("INSERT INTO suscripciones(taller_id,plan,estado) VALUES (?,'FREE','TRIAL')", workshop);
        String email = marker + "@restricted.test";
        long user = Objects.requireNonNull(owner.queryForObject("""
                INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version)
                VALUES (?,?,?,'ADMIN',?,true,false,0) RETURNING id
                """, Long.class, "Restricted actor", email, new BCryptPasswordEncoder().encode(PASSWORD), workshop));
        return new Seed(user, workshop, email);
    }

    private record Seed(long userId, long workshopId, String email) { }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @ImportAutoConfiguration({DataSourceAutoConfiguration.class, JdbcTemplateAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class, TransactionAutoConfiguration.class})
    static class Configuration {
        @Bean static PersistenceManagedTypes managedTypes() {
            return PersistenceManagedTypes.of(User.class.getName(), Taller.class.getName(), Suscripcion.class.getName(),
                    SubscriptionProviderLink.class.getName(), AuthToken.class.getName());
        }
        @Bean UserRepository users(EntityManagerFactory factory) {
            return new JpaRepositoryFactory(SharedEntityManagerCreator.createSharedEntityManager(factory)).getRepository(UserRepository.class);
        }
        @Bean PasswordEncoder encoder() { return new BCryptPasswordEncoder(); }
        @Bean JwtUtils jwt() { return new JwtUtils(SECRET, java.time.Duration.ofHours(1), java.time.Duration.ofHours(12), "ordenfix-restricted-it", "ordenfix-api-restricted-it", 30); }
        @Bean AuthTokenRepository tokens(EntityManagerFactory factory) {
            return new JpaRepositoryFactory(SharedEntityManagerCreator.createSharedEntityManager(factory)).getRepository(AuthTokenRepository.class);
        }
        @Bean AccountVerificationTokenIssuer verificationIssuer(UserRepository users, AuthTokenRepository tokens,
                PlatformTransactionManager manager) {
            return new AccountVerificationTokenIssuer(users, tokens, 48, EmailDeliveryTestFixtures.admitting(), manager);
        }
        @Bean AccountSessionPolicy policy(UserRepository users, PasswordEncoder encoder, JwtUtils jwt) {
            return new AccountSessionPolicy(users, encoder, jwt);
        }
    }
}
