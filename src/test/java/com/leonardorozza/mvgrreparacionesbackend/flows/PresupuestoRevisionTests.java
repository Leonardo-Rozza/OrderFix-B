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
    void listPutsFirstTheBudgetThatCanBeAnsweredEvenOnATimestampTie() throws Exception {
        Fx f = fixture();
        long first = crear(f, items(1000));
        long second = crear(f, items(2000));
        long third = crear(f, items(3000));
        jdbc.update("UPDATE presupuestos SET created_at = (SELECT created_at FROM presupuestos WHERE id = ?) WHERE id IN (?, ?)",
                first, second, third);

        JsonNode list = node(authGet(root(f), f.token()).andExpect(status().isOk()));
        assertThat(list.get(0).get("id").asLong()).isEqualTo(third);
        assertThat(list.get(1).get("id").asLong()).isEqualTo(second);
        assertThat(list.get(2).get("id").asLong()).isEqualTo(first);
        authPost(root(f) + "/" + list.get(0).get("id").asLong() + "/aprobar", f.token()).andExpect(status().isOk());
    }

    @Test
    void budgetOfAnotherRepairStaysNotFoundForTheWorkshop() throws Exception {
        Fx a = fixture();
        Fx b = fixture();
        long foreign = crear(b, items(1000));
        crear(a, items(500));
        authPost(root(a) + "/" + foreign + "/aprobar", a.token()).andExpect(status().isNotFound());
    }

    // ===== F2 / D1 =====

    @Test
    void approvingOriginalReplacesTheEstimate() throws Exception {
        Fx f = fixture();
        jdbc.update("UPDATE reparaciones SET precio_estimado = 35000 WHERE id = ?", f.repairId());
        long id = crear(f, items(30000));
        authPost(root(f) + "/" + id + "/aprobar", f.token()).andExpect(status().isOk());
        JsonNode r = repair(f);
        assertThat(r.get("precioEstimado").decimalValue()).isEqualByComparingTo("30000");
        assertThat(r.path("precioFinal").isNull()).isTrue();
    }

    @Test
    void approvingOriginalSetsTheEstimateWhenThereWasNone() throws Exception {
        Fx f = fixture();
        long id = crear(f, items(100000));
        authPost(root(f) + "/" + id + "/aprobar", f.token()).andExpect(status().isOk());
        assertThat(repair(f).get("precioEstimado").decimalValue()).isEqualByComparingTo("100000");
    }

    @Test
    void approvingAdicionalAddsToTheEstimate() throws Exception {
        Fx f = fixture();
        long original = crear(f, items(10000));
        authPost(root(f) + "/" + original + "/aprobar", f.token()).andExpect(status().isOk());
        long extra = crear(f, itemsTipo(2500, "ADICIONAL"));
        authPost(root(f) + "/" + extra + "/aprobar", f.token()).andExpect(status().isOk());
        assertThat(repair(f).get("precioEstimado").decimalValue()).isEqualByComparingTo("12500");
    }

    @Test
    void approvingAdicionalWithoutEstimateCountsNullAsZero() throws Exception {
        Fx f = fixture();
        long extra = crear(f, itemsTipo(2500, "ADICIONAL"));
        authPost(root(f) + "/" + extra + "/aprobar", f.token()).andExpect(status().isOk());
        assertThat(repair(f).get("precioEstimado").decimalValue()).isEqualByComparingTo("2500");
    }

    @Test
    void rejectingLeavesTheEstimate() throws Exception {
        Fx f = fixture();
        jdbc.update("UPDATE reparaciones SET precio_estimado = 35000 WHERE id = ?", f.repairId());
        long id = crear(f, items(30000));
        authPost(root(f) + "/" + id + "/rechazar", f.token()).andExpect(status().isOk());
        assertThat(repair(f).get("precioEstimado").decimalValue()).isEqualByComparingTo("35000");
    }

    @Test
    void publicApprovalAlsoSetsTheEstimate() throws Exception {
        Fx f = fixture();
        long id = crear(f, items(42000));
        publico(f, "aprobar", id).andExpect(status().isOk());
        assertThat(repair(f).get("precioEstimado").decimalValue()).isEqualByComparingTo("42000");
    }

    @Test
    void approvingAdicionalPastTheEstimateLimitIs400AndChangesNothing() throws Exception {
        Fx f = fixture();
        jdbc.update("UPDATE reparaciones SET precio_estimado = 99999000 WHERE id = ?", f.repairId());
        long extra = crear(f, itemsTipo(1000, "ADICIONAL"));
        String estadoRep = repair(f).get("estado").asText();

        for (ResultActions answer : List.of(
                authPost(root(f) + "/" + extra + "/aprobar", f.token()),
                publico(f, "aprobar", extra))) {
            JsonNode err = node(answer.andExpect(status().isBadRequest()));
            assertThat(err.path("message").asText())
                    .isEqualTo("Con este adicional el precio estimado supera el máximo permitido.");
        }
        JsonNode r = repair(f);
        assertThat(r.get("precioEstimado").decimalValue()).isEqualByComparingTo("99999000");
        assertThat(r.get("estado").asText()).isEqualTo(estadoRep);
        assertThat(jdbc.queryForObject("SELECT estado FROM presupuestos WHERE id = ?", String.class, extra))
                .isEqualTo("PENDIENTE");

        long fits = crear(f, itemsTipo(999, "ADICIONAL"));
        authPost(root(f) + "/" + fits + "/aprobar", f.token()).andExpect(status().isOk());
        assertThat(repair(f).get("precioEstimado").decimalValue()).isEqualByComparingTo("99999999");
    }

    // ===== F3 =====

    private ResultActions crearRaw(Fx f, Map<String, Object> body) throws Exception {
        return authPost(root(f), f.token(), json(body));
    }

    private Map<String, Object> item(int cantidad, Object precio) {
        return Map.of("descripcion", "X", "cantidad", cantidad, "precioUnitario", precio);
    }

    @Test
    void quantityAboveTheLimitIs400() throws Exception {
        Fx f = fixture();
        JsonNode err = node(crearRaw(f, Map.of("items", List.of(item(10000, 1))))
                .andExpect(status().isBadRequest()));
        assertThat(err.path("code").asText()).isNotEqualTo("DATOS_INVALIDOS");
        assertThat(err.path("message").asText()).contains("La cantidad máxima por ítem es 9999.");
        crearRaw(f, Map.of("items", List.of(item(9999, 1)))).andExpect(status().isCreated());
    }

    @Test
    void validityAboveTheLimitIs400() throws Exception {
        Fx f = fixture();
        for (int dias : List.of(366, 2000000000)) {
            JsonNode err = node(crearRaw(f, Map.of("validezDias", dias, "items", List.of(item(1, 1))))
                    .andExpect(status().isBadRequest()));
            assertThat(err.path("message").asText()).contains("La validez máxima es de 365 días.");
        }
        crearRaw(f, Map.of("validezDias", 365, "items", List.of(item(1, 1)))).andExpect(status().isCreated());
    }

    @Test
    void cloneValidityIsBoundedToo() throws Exception {
        Fx f = fixture();
        long id = crear(f, items(1000));
        JsonNode err = node(authPost(root(f) + "/" + id + "/represupuestar", f.token(), json(Map.of("validezDias", 2000000000,
                        "items", List.of(item(1, 1)))))
                .andExpect(status().isBadRequest()));
        assertThat(err.path("message").asText()).contains("La validez máxima es de 365 días.");
    }

    @Test
    void moreThanFiftyItemsIs400() throws Exception {
        Fx f = fixture();
        List<Map<String, Object>> many = new ArrayList<>();
        for (int i = 0; i < 51; i++) many.add(item(1, 1));
        JsonNode err = node(crearRaw(f, Map.of("items", many)).andExpect(status().isBadRequest()));
        assertThat(err.path("message").asText()).contains("Un presupuesto admite hasta 50 ítems.");
        crearRaw(f, Map.of("items", many.subList(0, 50))).andExpect(status().isCreated());
    }

    @Test
    void totalAboveTheColumnLimitIs400WithAClearMessage() throws Exception {
        Fx f = fixture();
        JsonNode err = node(crearRaw(f, Map.of("items", List.of(item(9999, 99999999))))
                .andExpect(status().isBadRequest()));
        assertThat(err.path("message").asText()).isEqualTo("El total del presupuesto supera el máximo permitido.");
        // several items that individually fit but add up past the limit
        crearRaw(f, Map.of("items", List.of(item(1, 99999999), item(1, 99999999))))
                .andExpect(status().isBadRequest());
    }

    // ===== F4 =====

    @Test
    void qualityIsKeptOnlyOnSpareParts() throws Exception {
        Fx f = fixture();
        JsonNode created = node(crearRaw(f, Map.of("items", List.of(
                Map.of("descripcion", "Mano de obra", "cantidad", 1, "precioUnitario", 100,
                        "tipoItem", "MANO_DE_OBRA", "calidad", "ALTERNATIVO"),
                Map.of("descripcion", "Sin tipo", "cantidad", 1, "precioUnitario", 100, "calidad", "ORIGINAL"),
                Map.of("descripcion", "Pantalla", "cantidad", 1, "precioUnitario", 100,
                        "tipoItem", "REPUESTO", "calidad", "ALTERNATIVO"))))
                .andExpect(status().isCreated()));
        assertThat(created.get("items").get(0).path("calidad").isNull()).isTrue();
        assertThat(created.get("items").get(1).path("calidad").isNull()).isTrue();
        assertThat(created.get("items").get(2).get("calidad").asText()).isEqualTo("ALTERNATIVO");
    }
}
