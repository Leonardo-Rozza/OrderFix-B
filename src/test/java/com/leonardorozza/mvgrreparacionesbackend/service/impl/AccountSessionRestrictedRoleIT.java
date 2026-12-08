package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.auth0.jwt.interfaces.DecodedJWT;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.*;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.AuthResponseDto;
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
 * Session issuance under an application role that cannot read the protected paid subscription columns.
 * Real PostgreSQL, Flyway, JPA, BCrypt and JWT; the role has ordinary-column subscription grants only.
 */
@Testcontainers
class AccountSessionRestrictedRoleIT {
    private static final String ROLE = "session_restricted_app";
    private static final String ROLE_PASSWORD = "session-restricted-fixture";
    private static final String PASSWORD = "restricted-session-password-123";
    private static final String SECRET = "restricted-session-synthetic-jwt-secret-32-bytes";

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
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
        @Bean JwtUtils jwt() { return new JwtUtils(SECRET, 3_600_000, "ordenfix-restricted-it", "ordenfix-api-restricted-it", 30); }
        @Bean AccountSessionPolicy policy(UserRepository users, PasswordEncoder encoder, JwtUtils jwt) {
            return new AccountSessionPolicy(users, encoder, jwt);
        }
    }
}
