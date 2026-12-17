package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Decision D2: without PRO access only the workshop owner (titular) signs in; nothing is deleted. */
class PlanSoloTitularTests extends IntegrationTestBase {

    private static final String CODIGO = "PLAN_FREE_SOLO_TITULAR";
    private static final String MENSAJE =
            "Tu taller volvió al plan gratis. Pedile al titular que active PRO para volver a entrar.";

    @Autowired private BusinessCalendar calendario;

    private String emailTitular;
    private String emailEmpleado;

    private String empleado(String admin) throws Exception {
        emailEmpleado = "empleado-" + UUID.randomUUID() + "@test.com";
        authPost("/api/usuarios", admin, json(Map.of(
                "username", "Empleado", "email", emailEmpleado, "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail(emailEmpleado);
        return login(emailEmpleado, "secret123");
    }

    private String titular(String nombre) throws Exception {
        emailTitular = "titular-" + UUID.randomUUID() + "@test.com";
        return registrar(nombre, emailTitular);
    }

    private ResultActions intentoDeLogin(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType("application/json")
                .content(json(Map.of("email", email, "password", password))));
    }

    private void bloqueado(ResultActions accion) throws Exception {
        JsonNode error = node(accion.andExpect(status().isForbidden()));
        assertThat(error.get("code").asText()).isEqualTo(CODIGO);
        assertThat(error.get("message").asText()).isEqualTo(MENSAJE);
    }

    @Test
    void alTerminarElTrialElEmpleadoNoEntraNiConSesionAbiertaYVuelveConPro() throws Exception {
        String admin = titular("Taller Solo Titular");
        String sesionEmpleado = empleado(admin);
        authGet("/api/suscripcion", sesionEmpleado).andExpect(status().isOk());

        // The trial ended yesterday (Argentine date); the 03:00 cron has not run yet.
        var suscripcion = suscripcionRepository.findByTallerId(tallerIdFromToken(admin)).orElseThrow();
        suscripcion.setFechaFinTrial(calendario.hoy().minusDays(1));
        suscripcionRepository.save(suscripcion);

        bloqueado(authGet("/api/suscripcion", sesionEmpleado));
        bloqueado(authGet("/api/reparaciones", sesionEmpleado));
        bloqueado(authPost("/api/auth/refresh", sesionEmpleado));
        bloqueado(intentoDeLogin(emailEmpleado, "secret123"));
        // A wrong password is still an ordinary 401: the block never reveals anything before authentication.
        intentoDeLogin(emailEmpleado, "incorrecta").andExpect(status().isUnauthorized());

        // The owner is never blocked, with the old session or a fresh login.
        authGet("/api/suscripcion", admin).andExpect(status().isOk());
        login(emailTitular, "secret123");

        // Nothing was deleted or deactivated: PRO again and the same employee works again.
        activarPro(admin);
        authGet("/api/suscripcion", sesionEmpleado).andExpect(status().isOk());
        login(emailEmpleado, "secret123");
    }

    @Test
    void conPlanFreeActivoElEmpleadoQueQuedoTambienQuedaFueraYElTitularSigue() throws Exception {
        String admin = titular("Taller Free Emp");
        String sesionEmpleado = empleado(admin);
        configurarSuscripcion(admin, PlanType.FREE, EstadoSuscripcion.ACTIVA);

        bloqueado(authGet("/api/suscripcion", sesionEmpleado));
        authGet("/api/suscripcion", admin).andExpect(status().isOk());
        // Public endpoints are unaffected.
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/actuator/health")).andReturn();
    }

    @Test
    void unTallerFreeConSoloSuTitularNoVeCambios() throws Exception {
        String admin = titular("Taller Free Solo");
        configurarSuscripcion(admin, PlanType.FREE, EstadoSuscripcion.ACTIVA);

        authGet("/api/suscripcion", admin).andExpect(status().isOk());
        authGet("/api/reparaciones", admin).andExpect(status().isOk());
        login(emailTitular, "secret123");
    }

    @Test
    void elTallerPagoVencidoTambienDejaAfueraAlEmpleado() throws Exception {
        String admin = titular("Taller Pro Vencido Emp");
        String sesionEmpleado = empleado(admin);
        configurarSuscripcion(admin, PlanType.PRO, EstadoSuscripcion.VENCIDA);

        bloqueado(authGet("/api/suscripcion", sesionEmpleado));
        authGet("/api/suscripcion", admin).andExpect(status().isOk());
    }
}
