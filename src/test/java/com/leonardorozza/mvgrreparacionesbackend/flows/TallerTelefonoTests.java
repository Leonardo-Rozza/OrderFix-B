package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosurePolicy;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The workshop owner edits the public contact phone used by the tracking page. */
class TallerTelefonoTests extends IntegrationTestBase {

    @Autowired private JdbcTemplate jdbc;

    private Map<String, String> body(String telefono) {
        return Map.of("telefono", telefono);
    }

    @Test
    void adminActualizaElTelefonoDeSuTallerYRecibeElPerfil() throws Exception {
        String admin = registrar("Taller Telefono Ok", "tel-ok@test.com");

        JsonNode perfil = node(authPatch("/api/taller/telefono", admin, json(body("  +54 9 11 5555-1234 ")))
                .andExpect(status().isOk()));

        assertThat(perfil.get("taller").get("telefono").asText()).isEqualTo("+54 9 11 5555-1234");
        assertThat(node(authGet("/api/perfil", admin).andExpect(status().isOk()))
                .get("taller").get("telefono").asText()).isEqualTo("+54 9 11 5555-1234");
    }

    @Test
    void otroTallerNoSeToca() throws Exception {
        String admin = registrar("Taller Telefono A", "tel-a@test.com");
        String otro = registrar("Taller Telefono B", "tel-b@test.com");

        authPatch("/api/taller/telefono", admin, json(body("1155550000"))).andExpect(status().isOk());

        assertThat(node(authGet("/api/perfil", otro).andExpect(status().isOk()))
                .get("taller").get("telefono").asText()).isEqualTo("1100000000");
    }

    @Test
    void unEmpleadoNoPuedeCambiarloEs403() throws Exception {
        String admin = registrar("Taller Telefono Emp", "tel-titular@test.com");
        activarPro(admin);
        authPost("/api/usuarios", admin, json(Map.of("username", "Emp", "email", "tel-emp@test.com")))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/auth/invitacion/aceptar").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("token", emails.ultimoToken("tel-emp@test.com"), "nuevaPassword", "secret123"))))
                .andExpect(status().isOk());
        String empleado = login("tel-emp@test.com", "secret123");

        authPatch("/api/taller/telefono", empleado, json(body("1155550000"))).andExpect(status().isForbidden());

        assertThat(node(authGet("/api/perfil", admin).andExpect(status().isOk()))
                .get("taller").get("telefono").asText()).isEqualTo("1100000000");
    }

    @Test
    void unTelefonoInvalidoEs400ConMensajeEnEspanol() throws Exception {
        String admin = registrar("Taller Telefono Mal", "tel-mal@test.com");

        for (String invalido : new String[] {"abc12345", "12345", "   ", "1".repeat(21)}) {
            authPatch("/api/taller/telefono", admin, json(body(invalido)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDACION_FALLIDA"));
        }
        authPatch("/api/taller/telefono", admin, "{}").andExpect(status().isBadRequest());

        JsonNode error = node(authPatch("/api/taller/telefono", admin, json(body("abc12345")))
                .andExpect(status().isBadRequest()));
        assertThat(error.toString()).contains("debe tener solo números");
        assertThat(node(authGet("/api/perfil", admin).andExpect(status().isOk()))
                .get("taller").get("telefono").asText()).isEqualTo("1100000000");
    }

    @Test
    void conLaCuentaEnCierreEs423() throws Exception {
        String admin = registrar("Taller Telefono Cierre", "tel-cierre@test.com");
        var schedule = WorkshopClosurePolicy.scheduleAt(Instant.now().minusSeconds(30).truncatedTo(ChronoUnit.SECONDS));
        jdbc.update("""
                UPDATE talleres SET cierre_estado = 'RESTRINGIDO', cierre_version = 1, cierre_referencia = ?,
                       cierre_confirmado_en = ?, cierre_reversible_hasta = ?, cierre_eliminacion_prevista_en = ?
                 WHERE id = (SELECT taller_id FROM users WHERE email = ?)
                """, UUID.randomUUID(), Timestamp.from(schedule.confirmedAt()),
                Timestamp.from(schedule.reversibleUntil()), Timestamp.from(schedule.deletionExpectedBy()),
                "tel-cierre@test.com");

        authPatch("/api/taller/telefono", admin, json(body("1155550000")))
                .andExpect(status().is(423))
                .andExpect(jsonPath("$.code").value("CUENTA_EN_CIERRE"));
    }

    @Test
    void sinSesionNoSePuedeCambiar() throws Exception {
        mvc.perform(patch("/api/taller/telefono").contentType(MediaType.APPLICATION_JSON)
                .content(json(body("1155550000")))).andExpect(status().isForbidden());
    }
}
