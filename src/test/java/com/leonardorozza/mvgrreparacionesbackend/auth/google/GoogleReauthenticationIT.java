package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureReauthenticationService;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.reauth.ExportReauthenticationPurpose;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.reauth.ExportReauthenticationService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.utils.jwt.JwtUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Objects;
import java.util.UUID;

import static com.leonardorozza.mvgrreparacionesbackend.auth.google.FakeGoogleTokenVerifier.credential;
import static com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosurePurpose.CERRAR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** PostgreSQL + Flyway latest: the owner of a Google-only account confirms export and closure with Google. */
@SpringBootTest(properties = {
        "spring.config.import=", "spring.config.additional-location=",
        "spring.config.location=optional:classpath:/application.properties", "exports.jobs.enabled=false",
        "mail.enabled=false", "mercadopago.enabled=false", "mercadopago.checkout-enabled=false",
        "photos.private.enabled=false"})
@Import(GoogleReauthenticationIT.FakeVerifierConfiguration.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class GoogleReauthenticationIT {

    @TestConfiguration
    static class FakeVerifierConfiguration {
        @Bean @Primary GoogleTokenVerifier fakeGoogleTokenVerifier() { return new FakeGoogleTokenVerifier(); }
    }

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("ordenfix_google_reauth").withUsername("ordenfix").withPassword("ordenfix");

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.PostgreSQLDialect");
    }

    @Autowired ExportReauthenticationService exportReauth;
    @Autowired WorkshopClosureReauthenticationService closureReauth;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtUtils jwt;
    @Autowired UserRepository users;

    private record Owner(long userId, long workshopId, String sub, String email) {}

    /** A verified titular without a password, linked to a Google identity. */
    private Owner googleOwner() {
        long workshop = Objects.requireNonNull(jdbc.queryForObject(
                "INSERT INTO talleres(nombre,activo) VALUES ('Google reauth',true) RETURNING id", Long.class));
        String email = UUID.randomUUID() + "@google-reauth.synthetic.invalid";
        String sub = "sub-" + UUID.randomUUID();
        long user = Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO users(username,email,password,google_sub,role,taller_id,active,email_verificado,token_version)
                VALUES ('Google owner',?,NULL,?,'ADMIN',?,true,true,0) RETURNING id
                """, Long.class, email, sub, workshop));
        return new Owner(user, workshop, sub, email);
    }

    private String access(Owner owner) {
        var user = users.findSessionByIdAndTallerId(owner.userId(), owner.workshopId()).orElseThrow();
        return jwt.generateToken(new AuthenticatedUserPrincipal(user), owner.workshopId());
    }

    @Test
    void exportGrantIsIssuedWithAFreshGoogleCredentialOfTheLinkedAccount() {
        Owner owner = googleOwner();
        var grant = exportReauth.issue(access(owner), null, credential(owner.sub(), owner.email(), null),
                ExportReauthenticationPurpose.EXPORTAR);

        assertThat(grant.token()).matches("[A-Za-z0-9_-]{43}");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cuenta_reautenticaciones WHERE user_id = ?", Long.class, owner.userId()))
                .isEqualTo(1L);
    }

    @Test
    void exportGrantRejectsAnotherGoogleAccountAndAPasswordForAnAccountWithoutOne() {
        Owner owner = googleOwner();
        String access = access(owner);

        assertThatThrownBy(() -> exportReauth.issue(access, null, credential("someone-else", owner.email(), null),
                ExportReauthenticationPurpose.EXPORTAR))
                .isInstanceOfSatisfying(BadRequestException.class, e -> assertThat(e.getCode()).isEqualTo("GOOGLE_CONFIRMACION_INVALIDA"));
        assertThatThrownBy(() -> exportReauth.issue(access, "any-password", ExportReauthenticationPurpose.EXPORTAR))
                .isInstanceOfSatisfying(BadRequestException.class, e -> assertThat(e.getCode()).isEqualTo("PASSWORD_ACTUAL_INVALIDA"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cuenta_reautenticaciones WHERE user_id = ?", Long.class, owner.userId()))
                .isZero();
    }

    @Test
    void closureGrantIsIssuedWithAFreshGoogleCredentialAndRejectsAnotherAccount() {
        Owner owner = googleOwner();
        String access = access(owner);
        UUID operation = UUID.randomUUID();

        assertThatThrownBy(() -> closureReauth.issue(access, null, credential("someone-else", owner.email(), null), CERRAR, operation, operation))
                .isInstanceOfSatisfying(BadRequestException.class, e -> assertThat(e.getCode()).isEqualTo("GOOGLE_CONFIRMACION_INVALIDA"));
        var grant = closureReauth.issue(access, null, credential(owner.sub(), owner.email(), null), CERRAR, operation, operation);

        assertThat(grant.token()).matches("[A-Za-z0-9_-]{43}");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cuenta_cierre_confirmaciones WHERE user_id = ?", Long.class, owner.userId()))
                .isEqualTo(1L);
    }
}
