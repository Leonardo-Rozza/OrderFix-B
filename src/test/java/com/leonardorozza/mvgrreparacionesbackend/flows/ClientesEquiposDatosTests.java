package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Clientes and Equipos review: phones match by digits, emails by case, bad sorts answer 400. */
class ClientesEquiposDatosTests extends IntegrationTestBase {

    @Autowired private JdbcTemplate jdbc;

    private Map<String, Object> cliente(String nombre, String telefono, String email) {
        Map<String, Object> body = new HashMap<>();
        body.put("nombre", nombre);
        body.put("apellido", "Prueba");
        body.put("telefono", telefono);
        if (email != null) body.put("email", email);
        return body;
    }

    private JsonNode error(ResultActions r, int status, String code) throws Exception {
        JsonNode body = node(r.andExpect(status().is(status)));
        assertThat(body.get("code").asText()).isEqualTo(code);
        assertThat(body.get("message").asText()).isNotBlank();
        return body;
    }

    // ---- D1: phones match by digits ----

    @Test
    void createRefusesSameDigitsInAnotherFormat() throws Exception {
        String t = registrar("Taller Digitos", "digitos@test.com");
        authPost("/api/clientes", t, json(cliente("A", "1140002222", null))).andExpect(status().isOk());

        error(authPost("/api/clientes", t, json(cliente("B", "11 4000-2222", null))),
                409, "CLIENTE_TELEFONO_DUPLICADO");
        error(authPost("/api/clientes", t, json(cliente("B", "(11) 4000 2222", null))),
                409, "CLIENTE_TELEFONO_DUPLICADO");
        error(authPost("/api/clientes", t, json(cliente("B", "1140002222", null))),
                409, "CLIENTE_TELEFONO_DUPLICADO");
    }

    @Test
    void samePhoneInAnotherWorkshopIsAllowed() throws Exception {
        String a = registrar("Taller Dig A", "dig-a@test.com");
        String b = registrar("Taller Dig B", "dig-b@test.com");
        authPost("/api/clientes", a, json(cliente("A", "1140003333", null))).andExpect(status().isOk());
        authPost("/api/clientes", b, json(cliente("A", "11 4000-3333", null))).andExpect(status().isOk());
    }

    @Test
    void updateRefusesAnotherCustomersDigitsButAllowsItsOwnInAnotherFormat() throws Exception {
        String t = registrar("Taller Dig Upd", "dig-upd@test.com");
        authPost("/api/clientes", t, json(cliente("A", "1140004444", null))).andExpect(status().isOk());
        long otro = idOf(authPost("/api/clientes", t, json(cliente("B", "1140005555", null)))
                .andExpect(status().isOk()));

        error(authPut("/api/clientes/" + otro, t, json(cliente("B", "11 4000-4444", null))),
                409, "CLIENTE_TELEFONO_DUPLICADO");

        JsonNode ok = node(authPut("/api/clientes/" + otro, t, json(cliente("B", "11 4000-5555", null)))
                .andExpect(status().isOk()));
        assertThat(ok.get("telefono").asText()).isEqualTo("11 4000-5555");
    }

    @Test
    void legacyDuplicateCanStillBeEditedWhenItsPhoneAndEmailStayTheSame() throws Exception {
        String t = registrar("Taller Dig Legacy", "dig-legacy@test.com");
        authPost("/api/clientes", t, json(cliente("A", "1140006666", "legacy@x.com"))).andExpect(status().isOk());
        long legado = idOf(authPost("/api/clientes", t, json(cliente("B", "1140007777", null)))
                .andExpect(status().isOk()));
        // Data saved before the digits and case-insensitive rules: same digits, email differing only in case.
        jdbc.update("UPDATE clientes SET telefono = ?, email = ? WHERE id = ?", "11 4000-6666", "LEGACY@x.com", legado);

        Map<String, Object> soloNombre = cliente("B renombrado", "11 4000-6666", "LEGACY@x.com");
        JsonNode ok = node(authPut("/api/clientes/" + legado, t, json(soloNombre)).andExpect(status().isOk()));
        assertThat(ok.get("nombre").asText()).isEqualTo("B renombrado");

        // Changing to a number another customer already uses is still refused.
        authPost("/api/clientes", t, json(cliente("C", "1140008888", null))).andExpect(status().isOk());
        error(authPut("/api/clientes/" + legado, t, json(cliente("B", "11 4000-8888", "LEGACY@x.com"))),
                409, "CLIENTE_TELEFONO_DUPLICADO");
    }

    @Test
    void quickIntakeReusesTheCustomerWhoseDigitsMatch() throws Exception {
        String t = registrar("Taller Dig Rapido", "dig-rapido@test.com");
        long existente = idOf(authPost("/api/clientes", t, json(cliente("Ana", "1140006666", null)))
                .andExpect(status().isOk()));

        JsonNode ir = node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "Otra", "clienteTelefono", "11 4000-6666",
                "equipoMarca", "M", "equipoModelo", "X", "descripcionProblema", "z")))
                .andExpect(status().isCreated()));
        assertThat(ir.get("clienteId").asLong()).isEqualTo(existente);
        assertThat(node(authGet("/api/clientes?size=50", t)).get("content").size()).isEqualTo(1);
    }

    // ---- C5: emails and blanks ----

    @Test
    void duplicateEmailIsRefusedIgnoringCaseOnCreateAndUpdate() throws Exception {
        String t = registrar("Taller Email CI", "email-ci@test.com");
        authPost("/api/clientes", t, json(cliente("A", "1150001111", "Caro@X.com"))).andExpect(status().isOk());

        error(authPost("/api/clientes", t, json(cliente("B", "1150002222", "caro@x.com"))),
                409, "CLIENTE_EMAIL_DUPLICADO");

        long otro = idOf(authPost("/api/clientes", t, json(cliente("C", "1150003333", null)))
                .andExpect(status().isOk()));
        error(authPut("/api/clientes/" + otro, t, json(cliente("C", "1150003333", "CARO@x.com"))),
                409, "CLIENTE_EMAIL_DUPLICADO");

        // Own email in another case is not a duplicate; stored as typed.
        long propio = idOf(authPost("/api/clientes", t, json(cliente("D", "1150004444", "dora@x.com")))
                .andExpect(status().isOk()));
        JsonNode upd = node(authPut("/api/clientes/" + propio, t, json(cliente("D", "1150004444", "Dora@X.com")))
                .andExpect(status().isOk()));
        assertThat(upd.get("email").asText()).isEqualTo("Dora@X.com");
    }

    @Test
    void blankOptionalFieldsBecomeNullSoCustomersWithoutEmailCoexist() throws Exception {
        String t = registrar("Taller Blank", "blank@test.com");
        Map<String, Object> a = cliente("  A  ", " 1150005555 ", "");
        a.put("direccion", "   ");
        JsonNode r = node(authPost("/api/clientes", t, json(a)).andExpect(status().isOk()));
        assertThat(r.get("email").isNull()).isTrue();
        assertThat(r.get("direccion").isNull()).isTrue();
        assertThat(r.get("nombre").asText()).isEqualTo("A");
        assertThat(r.get("telefono").asText()).isEqualTo("1150005555");

        Map<String, Object> b = cliente("B", "1150006666", "");
        JsonNode r2 = node(authPost("/api/clientes", t, json(b)).andExpect(status().isOk()));
        assertThat(r2.get("email").isNull()).isTrue();
    }

    @Test
    void equipmentTrimsAndNullsBlankOptionalFields() throws Exception {
        String t = registrar("Taller Equipo Blank", "equipo-blank@test.com");
        long c = idOf(authPost("/api/clientes", t, json(cliente("A", "1150007777", null))).andExpect(status().isOk()));
        Map<String, Object> body = new HashMap<>();
        body.put("marca", " Apple ");
        body.put("modelo", " iPhone ");
        body.put("imei", "  ");
        body.put("color", "");
        body.put("descripcion", "   ");
        body.put("clienteId", c);
        JsonNode e = node(authPost("/api/equipos", t, json(body)).andExpect(status().isCreated()));
        assertThat(e.get("marca").asText()).isEqualTo("Apple");
        assertThat(e.get("modelo").asText()).isEqualTo("iPhone");
        assertThat(e.get("imei").isNull()).isTrue();
        assertThat(e.get("color").isNull()).isTrue();
        assertThat(e.get("descripcion").isNull()).isTrue();

        body.put("color", " Negro ");
        JsonNode upd = node(authPut("/api/equipos/" + e.get("id").asLong(), t, json(body)).andExpect(status().isOk()));
        assertThat(upd.get("color").asText()).isEqualTo("Negro");
        assertThat(upd.get("imei").isNull()).isTrue();
    }

    // ---- C4: sort ----

    @Test
    void unknownSortAnswers400WithCodeAndValidSortsKeepWorking() throws Exception {
        String t = registrar("Taller Sort", "sort@test.com");
        long c = idOf(authPost("/api/clientes", t, json(cliente("A", "1150008888", null))).andExpect(status().isOk()));
        authPost("/api/equipos", t, json(Map.of("marca", "M", "modelo", "X", "clienteId", c)))
                .andExpect(status().isCreated());

        error(authGet("/api/clientes?sort=foo,asc", t), 400, "ORDEN_INVALIDO");
        error(authGet("/api/equipos?sort=foo,asc", t), 400, "ORDEN_INVALIDO");

        for (String s : new String[]{"nombre,asc", "nombre,desc", "apellido,asc", "id,desc", "id,asc"}) {
            authGet("/api/clientes?sort=" + s, t).andExpect(status().isOk());
        }
        for (String s : new String[]{"id,desc", "id,asc", "marca,asc", "modelo,asc", "cliente.nombre,asc"}) {
            authGet("/api/equipos?sort=" + s, t).andExpect(status().isOk());
        }
    }
}
