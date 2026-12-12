package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.auth0.jwt.JWT;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosurePolicy;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import com.leonardorozza.mvgrreparacionesbackend.utils.jwt.JwtUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthRefreshTests extends IntegrationTestBase {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private JwtUtils jwt;
    @Autowired private UserRepository users;

    @Test
    void loginAndRegistrationEmitSidAndAuthTime() throws Exception {
        String registered = registrar("Taller sid", "refresh-sid@test.com");
        String logged = login("refresh-sid@test.com", "secret123");

        for (String token : new String[] {registered, logged}) {
            DecodedJWT decoded = JWT.decode(token);
            assertThat(UUID.fromString(decoded.getClaim("sid").asString())).isNotNull();
            assertThat(Instant.ofEpochSecond(decoded.getClaim("auth_time").asLong()))
                    .isBetween(Instant.now().minusSeconds(60), Instant.now().plusSeconds(5));
        }
        assertThat(JWT.decode(registered).getClaim("sid").asString())
                .isNotEqualTo(JWT.decode(logged).getClaim("sid").asString());
    }

    @Test
    void refreshKeepsTheSessionAndRotatesTheToken() throws Exception {
        registrar("Taller refresh", "refresh-ok@test.com");
        String current = login("refresh-ok@test.com", "secret123");
        Thread.sleep(1100);

        var response = authPost("/api/auth/refresh", current)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.type").value("Bearer"))
                .andExpect(jsonPath("$.email").value("refresh-ok@test.com"))
                .andExpect(jsonPath("$.emailVerificado").value(true));
        String renewed = node(response).get("token").asText();

        DecodedJWT before = JWT.decode(current);
        DecodedJWT after = JWT.decode(renewed);
        assertThat(renewed).isNotEqualTo(current);
        assertThat(after.getClaim("sid").asString()).isEqualTo(before.getClaim("sid").asString());
        assertThat(after.getClaim("auth_time").asLong()).isEqualTo(before.getClaim("auth_time").asLong());
        assertThat(after.getId()).isNotEqualTo(before.getId());
        assertThat(after.getExpiresAtAsInstant()).isAfter(before.getExpiresAtAsInstant());
        authGet("/api/suscripcion", renewed).andExpect(status().isOk());
    }

    @Test
    void refreshWithoutATokenIsForbidden() throws Exception {
        mvc.perform(post("/api/auth/refresh")).andExpect(status().isForbidden());
        authPost("/api/auth/refresh", "not-a-jwt").andExpect(status().isForbidden());
    }

    @Test
    void refreshWithARevokedTokenVersionIsRejected() throws Exception {
        registrar("Taller revocado", "refresh-revoked@test.com");
        String current = login("refresh-revoked@test.com", "secret123");
        jdbc.update("UPDATE users SET token_version = token_version + 1 WHERE email = ?", "refresh-revoked@test.com");

        authPost("/api/auth/refresh", current).andExpect(status().isForbidden());
    }

    @Test
    void refreshAfterTheMaxLifetimeAnswers401SesionVencida() throws Exception {
        registrar("Taller vencido", "refresh-expired@test.com");
        var user = users.findByEmail("refresh-expired@test.com").orElseThrow();
        // exp = auth_time + max is a few seconds ago: still inside the verifier leeway, so the policy decides.
        String stale = jwt.generateToken(new AuthenticatedUserPrincipal(user), user.getTaller().getId(),
                UUID.randomUUID().toString(), Instant.now().minus(Duration.ofHours(12)).minusSeconds(5));

        authPost("/api/auth/refresh", stale)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESION_VENCIDA"))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void anUnverifiedEmailSessionCanKeepItselfAlive() throws Exception {
        String current = registrarSinVerificar("Taller sin verificar", "refresh-unverified@test.com");

        authGet("/api/clientes", current).andExpect(status().isForbidden());
        authPost("/api/auth/refresh", current)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailVerificado").value(false));
    }

    @Test
    void aClosureRestrictedAccountCanKeepItselfAlive() throws Exception {
        String current = registrar("Taller en cierre", "refresh-closure@test.com");
        var schedule = WorkshopClosurePolicy.scheduleAt(Instant.now().minusSeconds(30).truncatedTo(ChronoUnit.SECONDS));
        jdbc.update("""
                UPDATE talleres SET cierre_estado = 'RESTRINGIDO', cierre_version = 1, cierre_referencia = ?,
                       cierre_confirmado_en = ?, cierre_reversible_hasta = ?, cierre_eliminacion_prevista_en = ?
                 WHERE id = (SELECT taller_id FROM users WHERE email = ?)
                """, UUID.randomUUID(), Timestamp.from(schedule.confirmedAt()),
                Timestamp.from(schedule.reversibleUntil()), Timestamp.from(schedule.deletionExpectedBy()),
                "refresh-closure@test.com");

        authGet("/api/clientes", current).andExpect(status().is(423));
        var response = authPost("/api/auth/refresh", current).andExpect(status().isOk());
        String renewed = node(response).get("token").asText();
        assertThat(JWT.decode(renewed).getClaim("sid").asString())
                .isEqualTo(JWT.decode(current).getClaim("sid").asString());
        authGet("/api/perfil", renewed).andExpect(status().isOk());
    }
}
