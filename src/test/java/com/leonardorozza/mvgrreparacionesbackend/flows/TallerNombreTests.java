package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosurePolicy;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The workshop owner edits the name that customers and employees see. */
class TallerNombreTests extends IntegrationTestBase {

    private static final String URL = "/api/taller/nombre";

    @Autowired private JdbcTemplate jdbc;

    private Map<String, String> body(String nombre) {
        return Map.of("nombre", nombre);
    }

    private String nombreActual(String token) throws Exception {
        return node(authGet("/api/perfil", token).andExpect(status().isOk())).at("/taller/nombre").asText();
    }

    @Test
    void theOwnerRenamesTheWorkshopAndGetsTheProfileBack() throws Exception {
        String admin = registrar("Taller Nombre Ok", "nom-ok@test.com");

        JsonNode perfil = node(authPatch(URL, admin, json(body("  Ñandú & Cía. «El 1º» 📱  "))).andExpect(status().isOk()));

        assertThat(perfil.at("/taller/nombre").asText()).isEqualTo("Ñandú & Cía. «El 1º» 📱");
        assertThat(perfil.at("/taller/telefono").asText()).isEqualTo("1100000000");
        assertThat(nombreActual(admin)).isEqualTo("Ñandú & Cía. «El 1º» 📱");
    }

    @Test
    void customersSeeTheNewNameOnTheTrackingPageAndInWhatsapp() throws Exception {
        String admin = registrar("Taller Viejo", "nom-clientes@test.com");
        JsonNode orden = node(authPost("/api/reparaciones/ingreso-rapido", admin, json(Map.of(
                "clienteNombre", "Ana", "clienteTelefono", "1155550000", "equipoMarca", "Samsung",
                "equipoModelo", "A10", "descripcionProblema", "Pantalla rota")))
                .andExpect(status().isCreated())).get("reparacion");

        authPatch(URL, admin, json(body("Taller Nuevo"))).andExpect(status().isOk());

        String seguimiento = mvc.perform(get("/api/seguimiento/" + orden.get("codigoSeguimiento").asText()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(seguimiento).contains("Taller Nuevo").doesNotContain("Taller Viejo");
        JsonNode whatsapp = node(authGet("/api/reparaciones/" + orden.get("id").asLong() + "/whatsapp", admin)
                .andExpect(status().isOk()));
        assertThat(whatsapp.toString()).contains("Taller Nuevo").doesNotContain("Taller Viejo");
    }

    @Test
    void anotherWorkshopIsNotTouched() throws Exception {
        String admin = registrar("Taller Nombre A", "nom-a@test.com");
        String otro = registrar("Taller Nombre B", "nom-b@test.com");

        // Two workshops may share a name: it identifies nothing.
        authPatch(URL, admin, json(body("Taller Nombre B"))).andExpect(status().isOk());
        authPatch(URL, admin, json(body("Taller Nombre C"))).andExpect(status().isOk());

        assertThat(nombreActual(admin)).isEqualTo("Taller Nombre C");
        assertThat(nombreActual(otro)).isEqualTo("Taller Nombre B");
    }

    @Test
    void anEmployeeCannotRenameItButSeesTheNewName() throws Exception {
        String admin = registrar("Taller Nombre Emp", "nom-titular@test.com");
        activarPro(admin);
        authPost("/api/usuarios", admin, json(Map.of("username", "Emp", "email", "nom-emp@test.com")))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/auth/invitacion/aceptar").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("token", emails.ultimoToken("nom-emp@test.com"), "nuevaPassword", "secret123"))))
                .andExpect(status().isOk());
        String empleado = login("nom-emp@test.com", "secret123");

        authPatch(URL, empleado, json(body("Otro nombre"))).andExpect(status().isForbidden());
        assertThat(nombreActual(admin)).isEqualTo("Taller Nombre Emp");

        authPatch(URL, admin, json(body("Nombre nuevo"))).andExpect(status().isOk());
        assertThat(nombreActual(empleado)).isEqualTo("Nombre nuevo");
    }

    @Test
    void anUnusableNameIs400AndChangesNothing() throws Exception {
        String admin = registrar("Taller Nombre Mal", "nom-mal@test.com");

        for (String invalido : new String[] {"", "   ", "\n\t", "\u0000", "x".repeat(121)}) {
            authPatch(URL, admin, json(body(invalido)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDACION_FALLIDA"));
        }
        authPatch(URL, admin, "{}").andExpect(status().isBadRequest());
        authPatch(URL, admin, "{\"nombre\":null}").andExpect(status().isBadRequest());

        assertThat(nombreActual(admin)).isEqualTo("Taller Nombre Mal");
    }

    @Test
    void pastedLineBreaksAndControlCharactersBecomeOneSpace() throws Exception {
        String admin = registrar("Taller Nombre Pegado", "nom-pegado@test.com");

        authPatch(URL, admin, json(body("Celu\r\n\tExpress \u0000 Sur"))).andExpect(status().isOk());
        assertThat(nombreActual(admin)).isEqualTo("Celu Express Sur");

        authPatch(URL, admin, json(body("x".repeat(120)))).andExpect(status().isOk());
        assertThat(nombreActual(admin)).hasSize(120);
    }

    @Test
    void whileTheWorkshopIsClosingIs423() throws Exception {
        String admin = registrar("Taller Nombre Cierre", "nom-cierre@test.com");
        var schedule = WorkshopClosurePolicy.scheduleAt(Instant.now().minusSeconds(30).truncatedTo(ChronoUnit.SECONDS));
        jdbc.update("""
                UPDATE talleres SET cierre_estado = 'RESTRINGIDO', cierre_version = 1, cierre_referencia = ?,
                       cierre_confirmado_en = ?, cierre_reversible_hasta = ?, cierre_eliminacion_prevista_en = ?
                 WHERE id = (SELECT taller_id FROM users WHERE email = ?)
                """, UUID.randomUUID(), Timestamp.from(schedule.confirmedAt()),
                Timestamp.from(schedule.reversibleUntil()), Timestamp.from(schedule.deletionExpectedBy()),
                "nom-cierre@test.com");

        authPatch(URL, admin, json(body("Otro nombre")))
                .andExpect(status().is(423))
                .andExpect(jsonPath("$.code").value("CUENTA_EN_CIERRE"));
    }

    @Test
    void withoutASessionItCannotBeChanged() throws Exception {
        mvc.perform(patch(URL).contentType(MediaType.APPLICATION_JSON)
                .content(json(body("Otro nombre")))).andExpect(status().isForbidden());
    }
}
