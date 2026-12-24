package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Ganancias stage 1: unit cost snapshot per used part, ADMIN-only, and the profit of a repair. */
class GananciaRepuestoCostoTests extends IntegrationTestBase {

    @Autowired private JdbcTemplate jdbc;

    private record Fx(String admin, String employee, long repairId) { }

    private Fx fixture() throws Exception {
        String u = UUID.randomUUID().toString();
        String admin = registrar("Taller Ganancia " + u, "gan-" + u + "@test.com");
        activarPro(admin);
        String email = "emp-" + u + "@test.com";
        authPost("/api/usuarios", admin, json(Map.of(
                "username", "Empleado", "email", email, "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail(email);
        String employee = login(email, "secret123");
        return new Fx(admin, employee, repair(admin));
    }

    private long repair(String token) throws Exception {
        return node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "116" + (int) (Math.random() * 900000 + 100000),
                "equipoMarca", "Motorola", "equipoModelo", "G60", "descripcionProblema", "no carga")))
                .andExpect(status().isCreated())).at("/reparacion/id").asLong();
    }

    private long article(String token, String name, Integer cost) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of(
                "nombre", name, "precio", 1000, "stock", 50, "stockMinimo", 0));
        if (cost != null) body.put("costo", cost);
        return idOf(authPost("/api/inventario", token, json(body)).andExpect(status().isCreated()));
    }

    private void setArticleCost(String token, long articleId, int cost) throws Exception {
        authPut("/api/inventario/" + articleId, token, json(Map.of(
                "nombre", "Pieza", "precio", 1000, "costo", cost))).andExpect(status().isOk());
    }

    private ResultActions create(String token, long repairId, Long articleId, int qty, Object cost) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of(
                "nombre", "Parte", "precio", 1000, "reparacionId", repairId, "cantidad", qty));
        if (articleId != null) body.put("articuloId", articleId);
        if (cost != null) body.put("costo", cost);
        return authPost("/api/repuestos", token, json(body));
    }

    private long createdId(String token, long repairId, Long articleId, int qty, Object cost) throws Exception {
        return idOf(create(token, repairId, articleId, qty, cost).andExpect(status().isCreated()));
    }

    private ResultActions put(String token, long partId, long repairId, Map<String, Object> extra) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of(
                "nombre", "Parte", "precio", 1000, "reparacionId", repairId));
        body.putAll(extra);
        return authPut("/api/repuestos/" + partId, token, json(body));
    }

    private JsonNode part(String token, long partId) throws Exception {
        return node(authGet("/api/repuestos/" + partId, token).andExpect(status().isOk()));
    }

    private JsonNode detail(String token, long repairId) throws Exception {
        return node(authGet("/api/reparaciones/" + repairId, token).andExpect(status().isOk()));
    }

    private ResultActions patchCost(String token, long partId, Object body) throws Exception {
        return authPatch("/api/repuestos/" + partId + "/costo", token, json(body));
    }

    private void closeRepair(long repairId, String state) {
        jdbc.update("UPDATE reparaciones SET estado=? WHERE id=?", state, repairId);
    }

    // ---------------------------------------------------------------- snapshot

    @Test
    void linkedPartTakesTheArticleCostAndALaterArticleChangeDoesNotTouchIt() throws Exception {
        Fx f = fixture();
        long art = article(f.admin(), "Pin", 400);

        long p = createdId(f.admin(), f.repairId(), art, 2, null);
        assertThat(part(f.admin(), p).get("costo").decimalValue()).isEqualByComparingTo("400");

        setArticleCost(f.admin(), art, 999);

        assertThat(part(f.admin(), p).get("costo").decimalValue()).isEqualByComparingTo("400");
    }

    @Test
    void editingTheQuantityKeepsTheCostAndRelinkingToAnotherArticleRetakesIt() throws Exception {
        Fx f = fixture();
        long a = article(f.admin(), "A", 400);
        long b = article(f.admin(), "B", 700);
        long p = createdId(f.admin(), f.repairId(), a, 1, null);
        setArticleCost(f.admin(), a, 450);

        put(f.admin(), p, f.repairId(), Map.of("articuloId", a, "cantidad", 3)).andExpect(status().isOk());
        assertThat(part(f.admin(), p).get("costo").decimalValue()).isEqualByComparingTo("400");

        put(f.admin(), p, f.repairId(), Map.of("articuloId", b, "cantidad", 3)).andExpect(status().isOk());
        assertThat(part(f.admin(), p).get("costo").decimalValue()).isEqualByComparingTo("700");
    }

    @Test
    void anAdminCostOverridesTheArticleOnCreateAndZeroIsValid() throws Exception {
        Fx f = fixture();
        long art = article(f.admin(), "Pin", 400);

        long explicit = createdId(f.admin(), f.repairId(), art, 1, 123.45);
        long zero = createdId(f.admin(), f.repairId(), art, 1, 0);
        long free = createdId(f.admin(), f.repairId(), null, 1, 55);
        long freeNoCost = createdId(f.admin(), f.repairId(), null, 1, null);

        assertThat(part(f.admin(), explicit).get("costo").decimalValue()).isEqualByComparingTo("123.45");
        assertThat(part(f.admin(), zero).get("costo").decimalValue()).isEqualByComparingTo("0");
        assertThat(part(f.admin(), free).get("costo").decimalValue()).isEqualByComparingTo("55");
        assertThat(part(f.admin(), freeNoCost).get("costo").isNull()).isTrue();
    }

    @Test
    void anAdminPutSetsKeepsOrClearsTheCostAndUnlinkingKeepsIt() throws Exception {
        Fx f = fixture();
        long art = article(f.admin(), "Pin", 400);
        long p = createdId(f.admin(), f.repairId(), art, 1, null);

        // Absent -> keep.
        put(f.admin(), p, f.repairId(), Map.of("articuloId", art)).andExpect(status().isOk());
        assertThat(part(f.admin(), p).get("costo").decimalValue()).isEqualByComparingTo("400");
        // Explicit value -> set.
        put(f.admin(), p, f.repairId(), Map.of("articuloId", art, "costo", 10.5)).andExpect(status().isOk());
        assertThat(part(f.admin(), p).get("costo").decimalValue()).isEqualByComparingTo("10.5");
        // Unlinking keeps the stored cost.
        Map<String, Object> unlink = new HashMap<>();
        unlink.put("articuloId", null);
        put(f.admin(), p, f.repairId(), unlink).andExpect(status().isOk());
        assertThat(part(f.admin(), p).get("costo").decimalValue()).isEqualByComparingTo("10.5");
        // Explicit null -> clear.
        Map<String, Object> clear = new HashMap<>();
        clear.put("costo", null);
        put(f.admin(), p, f.repairId(), clear).andExpect(status().isOk());
        assertThat(part(f.admin(), p).get("costo").isNull()).isTrue();
    }

    // ---------------------------------------------------------------- ADMIN only

    @Test
    void anEmployeeNeverSeesOrSetsACostButTheirLinkedPartsStillTakeTheArticleCost() throws Exception {
        Fx f = fixture();
        long art = article(f.admin(), "Pin", 400);

        JsonNode created = node(create(f.employee(), f.repairId(), art, 1, 1).andExpect(status().isCreated()));
        long p = created.get("id").asLong();
        assertThat(created.get("costo").isNull()).isTrue();
        long free = idOf(create(f.employee(), f.repairId(), null, 1, 999).andExpect(status().isCreated()));

        // Stored: the article's cost for the linked part, nothing for the free-text one.
        assertThat(part(f.admin(), p).get("costo").decimalValue()).isEqualByComparingTo("400");
        assertThat(part(f.admin(), free).get("costo").isNull()).isTrue();

        // Every read hides it.
        assertThat(part(f.employee(), p).get("costo").isNull()).isTrue();
        JsonNode list = node(authGet("/api/repuestos", f.employee()).andExpect(status().isOk()));
        list.get("content").forEach(n -> assertThat(n.get("costo").isNull()).isTrue());
        JsonNode byRepair = node(authGet("/api/repuestos/reparacion/" + f.repairId(), f.employee())
                .andExpect(status().isOk()));
        assertThat(byRepair).isNotEmpty();
        byRepair.forEach(n -> assertThat(n.get("costo").isNull()).isTrue());
        JsonNode d = detail(f.employee(), f.repairId());
        assertThat(d.has("ganancia")).isTrue();
        assertThat(d.get("ganancia").isNull()).isTrue();
    }

    @Test
    void anEmployeeEditPreservesTheStoredCostAndIgnoresTheOneSent() throws Exception {
        Fx f = fixture();
        long art = article(f.admin(), "Pin", 400);
        long p = createdId(f.admin(), f.repairId(), art, 1, 250);

        JsonNode updated = node(put(f.employee(), p, f.repairId(), Map.of(
                "articuloId", art, "cantidad", 2, "costo", 1)).andExpect(status().isOk()));
        assertThat(updated.get("costo").isNull()).isTrue();
        assertThat(part(f.admin(), p).get("costo").decimalValue()).isEqualByComparingTo("250");

        Map<String, Object> clear = new HashMap<>();
        clear.put("costo", null);
        put(f.employee(), p, f.repairId(), clear).andExpect(status().isOk());
        assertThat(part(f.admin(), p).get("costo").decimalValue()).isEqualByComparingTo("250");
    }

    @Test
    void anEmployeeRelinkingTakesTheNewArticleCost() throws Exception {
        Fx f = fixture();
        long a = article(f.admin(), "A", 400);
        long b = article(f.admin(), "B", 700);
        long p = createdId(f.admin(), f.repairId(), a, 1, null);

        put(f.employee(), p, f.repairId(), Map.of("articuloId", b, "costo", 1)).andExpect(status().isOk());

        assertThat(part(f.admin(), p).get("costo").decimalValue()).isEqualByComparingTo("700");
    }

    // ---------------------------------------------------------------- PATCH

    @Test
    void patchSetsTheCostOnAClosedRepairWithoutTouchingTotalStockOrMovements() throws Exception {
        Fx f = fixture();
        long art = article(f.admin(), "Pin", null);
        long p = createdId(f.admin(), f.repairId(), art, 2, null);
        assertThat(part(f.admin(), p).get("costo").isNull()).isTrue();
        Integer movements = jdbc.queryForObject("SELECT COUNT(*) FROM movimientos_stock", Integer.class);
        BigDecimalHolder total = new BigDecimalHolder(detail(f.admin(), f.repairId()).get("total").decimalValue());
        int stock = node(authGet("/api/inventario/" + art, f.admin())).get("stock").asInt();
        closeRepair(f.repairId(), "ABANDONADO");

        // The ordinary edit stays refused on a closed repair...
        assertThat(node(put(f.admin(), p, f.repairId(), Map.of("articuloId", art, "cantidad", 2))
                .andExpect(status().isConflict())).get("code").asText()).isEqualTo("REPARACION_CERRADA");
        // ...but the cost has its own endpoint.
        JsonNode body = node(patchCost(f.admin(), p, Map.of("costo", 321.5)).andExpect(status().isOk()));

        assertThat(body.get("id").asLong()).isEqualTo(p);
        assertThat(body.get("costo").decimalValue()).isEqualByComparingTo("321.5");
        assertThat(part(f.admin(), p).get("costo").decimalValue()).isEqualByComparingTo("321.5");
        assertThat(detail(f.admin(), f.repairId()).get("total").decimalValue()).isEqualByComparingTo(total.value());
        assertThat(node(authGet("/api/inventario/" + art, f.admin())).get("stock").asInt()).isEqualTo(stock);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM movimientos_stock", Integer.class)).isEqualTo(movements);
        // Zero is a valid cost too.
        patchCost(f.admin(), p, Map.of("costo", 0)).andExpect(status().isOk());
        assertThat(part(f.admin(), p).get("costo").decimalValue()).isEqualByComparingTo("0");
    }

    private record BigDecimalHolder(java.math.BigDecimal value) { }

    @Test
    void patchRejectsEmployeesOtherWorkshopsAndInvalidCosts() throws Exception {
        Fx f = fixture();
        Fx other = fixture();
        long p = createdId(f.admin(), f.repairId(), null, 1, 10);

        patchCost(f.employee(), p, Map.of("costo", 5)).andExpect(status().isForbidden());
        assertThat(node(patchCost(other.admin(), p, Map.of("costo", 5)).andExpect(status().isNotFound()))
                .get("message").asText()).contains("Repuesto no encontrado");
        patchCost(f.admin(), 99999999L, Map.of("costo", 5)).andExpect(status().isNotFound());

        patchCost(f.admin(), p, Map.of("costo", -1)).andExpect(status().isBadRequest());
        patchCost(f.admin(), p, Map.of("costo", 123456789)).andExpect(status().isBadRequest());
        patchCost(f.admin(), p, Map.of("costo", 1.234)).andExpect(status().isBadRequest());
        patchCost(f.admin(), p, new HashMap<>(Map.of())).andExpect(status().isBadRequest());
        Map<String, Object> nullCost = new HashMap<>();
        nullCost.put("costo", null);
        patchCost(f.admin(), p, nullCost).andExpect(status().isBadRequest());

        assertThat(part(f.admin(), p).get("costo").decimalValue()).isEqualByComparingTo("10");
    }

    @Test
    void invalidCostsAreRejectedOnCreateAndUpdate() throws Exception {
        Fx f = fixture();
        long p = createdId(f.admin(), f.repairId(), null, 1, null);

        create(f.admin(), f.repairId(), null, 1, -1).andExpect(status().isBadRequest());
        create(f.admin(), f.repairId(), null, 1, 123456789).andExpect(status().isBadRequest());
        put(f.admin(), p, f.repairId(), Map.of("costo", 1.234)).andExpect(status().isBadRequest());
    }

    // ---------------------------------------------------------------- profit in the detail

    @Test
    void theDetailShowsTheProfitToAnAdminOnly() throws Exception {
        Fx f = fixture();
        fijarPrecioFinal(f.admin(), f.repairId(), 5000);
        createdId(f.admin(), f.repairId(), null, 2, 100);
        createdId(f.admin(), f.repairId(), null, 1, 0);

        JsonNode g = detail(f.admin(), f.repairId()).get("ganancia");

        // total = 5000 labour + 3 x 1000 parts; cost = 2 x 100.
        assertThat(g.get("total").decimalValue()).isEqualByComparingTo("8000");
        assertThat(g.get("costoRepuestos").decimalValue()).isEqualByComparingTo("200");
        assertThat(g.get("ganancia").decimalValue()).isEqualByComparingTo("7800");
        assertThat(g.get("repuestosSinCosto")).isEmpty();
        assertThat(detail(f.employee(), f.repairId()).get("ganancia").isNull()).isTrue();
        // Lists do not carry it.
        JsonNode list = node(authGet("/api/reparaciones", f.admin()).andExpect(status().isOk()));
        assertThat(list.toString()).doesNotContain("ganancia");
    }

    @Test
    void aMissingCostMakesTheProfitNullAndOffersTheArticleCostAsASuggestion() throws Exception {
        Fx f = fixture();
        long withCost = article(f.admin(), "Con costo", 300);
        long noCost = article(f.admin(), "Sin costo", null);
        long linked = createdId(f.admin(), f.repairId(), withCost, 1, null);
        long linkedNoCost = createdId(f.admin(), f.repairId(), noCost, 1, null);
        long freeNoCost = createdId(f.admin(), f.repairId(), null, 1, null);
        // The sale is registered before the cost is known: the ADMIN clears the snapshot.
        patchCost(f.admin(), linked, Map.of("costo", 250)).andExpect(status().isOk());
        jdbc.update("UPDATE repuestos SET costo=NULL WHERE id=?", linkedNoCost);

        JsonNode g = detail(f.admin(), f.repairId()).get("ganancia");

        assertThat(g.get("ganancia").isNull()).isTrue();
        assertThat(g.get("costoRepuestos").decimalValue()).isEqualByComparingTo("250");
        JsonNode missing = g.get("repuestosSinCosto");
        assertThat(missing).hasSize(2);
        assertThat(missing.get(0).get("id").asLong()).isEqualTo(linkedNoCost);
        assertThat(missing.get(0).get("nombre").asText()).isEqualTo("Parte");
        assertThat(missing.get(0).get("cantidad").asInt()).isEqualTo(1);
        assertThat(missing.get(0).get("costoSugerido").isNull()).isTrue();
        assertThat(missing.get(1).get("id").asLong()).isEqualTo(freeNoCost);
        assertThat(missing.get(1).get("costoSugerido").isNull()).isTrue();

        // A part loaded before its article had a cost: the article's current cost is only a suggestion.
        long later = createdId(f.admin(), f.repairId(), noCost, 1, null);
        setArticleCost(f.admin(), noCost, 180);
        JsonNode missing2 = detail(f.admin(), f.repairId()).at("/ganancia/repuestosSinCosto");
        assertThat(missing2.toString()).contains("\"id\":" + later);
        for (JsonNode m : missing2) {
            if (m.get("id").asLong() == later || m.get("id").asLong() == linkedNoCost) {
                assertThat(m.get("costoSugerido").decimalValue()).isEqualByComparingTo("180");
            }
        }
        // And the admin confirming it makes the profit appear once every part has a cost.
        for (JsonNode m : missing2) {
            patchCost(f.admin(), m.get("id").asLong(), Map.of("costo", 0)).andExpect(status().isOk());
        }
        assertThat(detail(f.admin(), f.repairId()).at("/ganancia/ganancia").isNumber()).isTrue();
    }

    @Test
    void returnedPartsOfACancelledRepairDoNotCostButTheOthersDo() throws Exception {
        Fx f = fixture();
        long art = article(f.admin(), "Pin", 400);
        long returned = createdId(f.admin(), f.repairId(), art, 1, null);
        long kept = createdId(f.admin(), f.repairId(), art, 1, null);
        long free = createdId(f.admin(), f.repairId(), null, 1, 70);

        authPatch("/api/reparaciones/" + f.repairId() + "/estado", f.admin(), json(Map.of(
                "estado", "CANCELADO", "precioFinal", 500, "repuestosSinDevolver", List.of(kept))))
                .andExpect(status().isOk());

        JsonNode d = detail(f.admin(), f.repairId());
        assertThat(part(f.admin(), returned).get("stockDevuelto").asBoolean()).isTrue();
        // Cancelled: only the review charge is owed; kept and free parts still cost the workshop.
        assertThat(d.at("/ganancia/total").decimalValue()).isEqualByComparingTo("500");
        assertThat(d.at("/ganancia/costoRepuestos").decimalValue()).isEqualByComparingTo("470");
        assertThat(d.at("/ganancia/ganancia").decimalValue()).isEqualByComparingTo("30");
        assertThat(free).isPositive();
    }

    @Test
    void aWarrantyRepairWithPartsShowsANegativeProfit() throws Exception {
        Fx f = fixture();
        fijarPrecioFinal(f.admin(), f.repairId(), 0);
        for (String estado : List.of("EN_PROCESO", "COMPLETADO", "ENTREGADO")) {
            authPatch("/api/reparaciones/" + f.repairId() + "/estado", f.admin(), json(Map.of("estado", estado)))
                    .andExpect(status().isOk());
        }
        long claim = node(authPost("/api/reparaciones/" + f.repairId() + "/garantia", f.admin(),
                json(Map.of("descripcionProblema", "vuelve a fallar"))).andExpect(status().isCreated()))
                .get("id").asLong();
        // The customer pays nothing: the part is free to them but costs the workshop.
        authPost("/api/repuestos", f.admin(), json(Map.of(
                "nombre", "Flex", "precio", 0, "reparacionId", claim, "cantidad", 2, "costo", 150)))
                .andExpect(status().isCreated());

        JsonNode g = detail(f.admin(), claim).get("ganancia");

        assertThat(g.get("total").decimalValue()).isEqualByComparingTo("0");
        assertThat(g.get("ganancia").decimalValue()).isEqualByComparingTo("-300");
    }

    // ---------------------------------------------------------------- tracking page

    @Test
    void thePublicTrackingPageNeverMentionsCosts() throws Exception {
        Fx f = fixture();
        long art = article(f.admin(), "Pin", 400);
        createdId(f.admin(), f.repairId(), art, 1, 333);
        String code = detail(f.admin(), f.repairId()).get("codigoSeguimiento").asText();

        String body = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/seguimiento/" + code))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("costo").doesNotContain("ganancia");
    }

    // ---------------------------------------------------------------- article cost in Inventario

    @Test
    void anEmployeeNeverReceivesTheArticleCost() throws Exception {
        Fx f = fixture();
        long id = article(f.admin(), "Pieza", 700);
        jdbc.update("UPDATE articulos SET stock_minimo=60 WHERE id=?", id); // also listed as low stock

        assertThat(node(authGet("/api/inventario/" + id, f.admin())).get("costo").decimalValue())
                .isEqualByComparingTo("700");
        assertThat(node(authGet("/api/inventario/" + id, f.employee())).get("costo").isNull()).isTrue();
        assertThat(node(authGet("/api/inventario", f.employee())).at("/content/0/costo").isNull()).isTrue();
        assertThat(node(authGet("/api/inventario/stock-bajo", f.employee())).at("/0/costo").isNull()).isTrue();
        assertThat(node(authPost("/api/inventario/" + id + "/ajuste", f.employee(),
                json(Map.of("delta", 1, "motivo", "conteo"))).andExpect(status().isOk()))
                .get("costo").isNull()).isTrue();
    }

    @Test
    void anEmployeeEditKeepsTheStoredArticleCostAndACostTheySendIsIgnored() throws Exception {
        Fx f = fixture();
        long id = article(f.admin(), "Pieza", 700);

        authPut("/api/inventario/" + id, f.employee(), json(Map.of("nombre", "Pieza B", "precio", 1000)))
                .andExpect(status().isOk());
        JsonNode response = node(authPut("/api/inventario/" + id, f.employee(),
                json(Map.of("nombre", "Pieza C", "precio", 1000, "costo", 1))).andExpect(status().isOk()));

        assertThat(response.get("costo").isNull()).isTrue();
        JsonNode stored = node(authGet("/api/inventario/" + id, f.admin()));
        assertThat(stored.get("nombre").asText()).isEqualTo("Pieza C");
        assertThat(stored.get("costo").decimalValue()).isEqualByComparingTo("700");

        long created = article(f.employee(), "Cargada por empleado", 5);
        assertThat(node(authGet("/api/inventario/" + created, f.admin())).get("costo").isNull()).isTrue();
    }

    @Test
    void anAdminEditStillReplacesOrClearsTheArticleCost() throws Exception {
        Fx f = fixture();
        long id = article(f.admin(), "Pieza", 700);

        setArticleCost(f.admin(), id, 900);
        assertThat(node(authGet("/api/inventario/" + id, f.admin())).get("costo").decimalValue())
                .isEqualByComparingTo("900");
        authPut("/api/inventario/" + id, f.admin(), json(Map.of("nombre", "Pieza", "precio", 1000)))
                .andExpect(status().isOk());
        assertThat(node(authGet("/api/inventario/" + id, f.admin())).get("costo").isNull()).isTrue();
    }
}
