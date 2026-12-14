package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Presupuestos review: latest-only answers, price side effect, bounds and item quality. */
class PresupuestoRevisionTests extends IntegrationTestBase {

    @Autowired private JdbcTemplate jdbc;

    private record Fx(String token, long repairId, String code) { }

    private Fx fixture() throws Exception {
        String u = UUID.randomUUID().toString();
        String token = registrar("Taller Rev " + u, "rev-" + u + "@test.com");
        JsonNode rep = node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "116700", "equipoMarca", "Motorola",
                "equipoModelo", "G60", "descripcionProblema", "no carga")))
                .andExpect(status().isCreated())).get("reparacion");
        return new Fx(token, rep.get("id").asLong(), rep.get("codigoSeguimiento").asText());
    }

    private String items(int precio) throws Exception {
        return json(Map.of("items", List.of(
                Map.of("descripcion", "Reparación", "cantidad", 1, "precioUnitario", precio))));
    }

    private String itemsTipo(int precio, String tipo) throws Exception {
        return json(Map.of("tipo", tipo, "items", List.of(
                Map.of("descripcion", "Reparación", "cantidad", 1, "precioUnitario", precio))));
    }

    private long crear(Fx f, String body) throws Exception {
        return idOf(authPost("/api/reparaciones/" + f.repairId() + "/presupuestos", f.token(), body)
                .andExpect(status().isCreated()));
    }

    private String root(Fx f) {
        return "/api/reparaciones/" + f.repairId() + "/presupuestos";
    }

    private JsonNode repair(Fx f) throws Exception {
        return node(authGet("/api/reparaciones/" + f.repairId(), f.token()).andExpect(status().isOk()));
    }

    private ResultActions publico(Fx f, String action, long id) throws Exception {
        return mvc.perform(post("/api/seguimiento/" + f.code() + "/presupuesto/" + action)
                .contentType(APPLICATION_JSON).content(json(Map.of("presupuestoId", id))));
    }

    // ===== F1 / D2 =====

    @Test
    void workshopCannotAnswerAReplacedBudget() throws Exception {
        Fx f = fixture();
        long old = crear(f, items(1000));
        long latest = idOf(authPost(root(f) + "/" + old + "/represupuestar", f.token()).andExpect(status().isCreated()));
        String estadoRep = repair(f).get("estado").asText();
        var before = jdbc.queryForList("SELECT id, estado, fecha_respuesta FROM presupuestos WHERE reparacion_id = ? ORDER BY id",
                f.repairId());

        for (String action : List.of("aprobar", "rechazar")) {
            JsonNode err = node(authPost(root(f) + "/" + old + "/" + action, f.token()).andExpect(status().isConflict()));
            assertThat(err.path("code").asText()).isEqualTo("PRESUPUESTO_DESACTUALIZADO");
            assertThat(err.path("message").asText()).isEqualTo("Este presupuesto fue reemplazado por uno más nuevo. Respondé el último.");
        }
        assertThat(repair(f).get("estado").asText()).isEqualTo(estadoRep);
        assertThat(jdbc.queryForList("SELECT id, estado, fecha_respuesta FROM presupuestos WHERE reparacion_id = ? ORDER BY id",
                f.repairId())).isEqualTo(before);

        authPost(root(f) + "/" + latest + "/aprobar", f.token()).andExpect(status().isOk());
    }

    @Test
    void budgetOfAnotherRepairStaysNotFoundForTheWorkshop() throws Exception {
        Fx a = fixture();
        Fx b = fixture();
        long foreign = crear(b, items(1000));
        crear(a, items(500));
        authPost(root(a) + "/" + foreign + "/aprobar", a.token()).andExpect(status().isNotFound());
    }
}
