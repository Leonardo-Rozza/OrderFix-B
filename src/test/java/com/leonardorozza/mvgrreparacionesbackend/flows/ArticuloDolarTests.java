package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Ganancias stage 3: cost in dollars, suggested price and "price behind", ADMIN only. */
class ArticuloDolarTests extends IntegrationTestBase {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private BusinessCalendar calendar;

    private record Fx(String admin, String employee) { }

    @BeforeEach
    @AfterEach
    void cleanRates() {
        jdbc.update("DELETE FROM dolar_cotizacion");
    }

    private Fx fixture() throws Exception {
        String u = UUID.randomUUID().toString();
        String admin = registrar("Taller Dolar " + u, "dol-" + u + "@test.com");
        activarPro(admin);
        String email = "emp-" + u + "@test.com";
        authPost("/api/usuarios", admin, json(Map.of(
                "username", "Empleado", "email", email, "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail(email);
        return new Fx(admin, login(email, "secret123"));
    }

    private void rate(String value) {
        jdbc.update("DELETE FROM dolar_cotizacion");
        jdbc.update("INSERT INTO dolar_cotizacion (fecha, valor, actualizado_at) VALUES (?, ?, CURRENT_TIMESTAMP)",
                calendar.hoy().minusDays(1), new BigDecimal(value));
    }

    private void settings(String token, Object own, Object markup) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("dolarPropio", own);
        body.put("recargo", markup);
        authPut("/api/precios/config", token, json(body)).andExpect(status().isOk());
    }

    private Map<String, Object> body(String name, Object price, Object cost, Object costUsd, boolean sendUsd) {
        Map<String, Object> body = new HashMap<>();
        body.put("nombre", name);
        body.put("precio", price);
        body.put("stock", 5);
        body.put("stockMinimo", 0);
        if (cost != null) body.put("costo", cost);
        if (sendUsd) body.put("costoUsd", costUsd);
        return body;
    }

    private ResultActions create(String token, String name, Object price, Object cost, Object costUsd)
            throws Exception {
        return authPost("/api/inventario", token, json(body(name, price, cost, costUsd, costUsd != null)));
    }

    private long createdId(String token, String name, Object price, Object cost, Object costUsd) throws Exception {
        return idOf(create(token, name, price, cost, costUsd).andExpect(status().isCreated()));
    }

    private JsonNode get(String token, long id) throws Exception {
        return node(authGet("/api/inventario/" + id, token).andExpect(status().isOk()));
    }

    private ResultActions put(String token, long id, Map<String, Object> body) throws Exception {
        return authPut("/api/inventario/" + id, token, json(body));
    }

    private BigDecimal storedCost(long id) {
        return jdbc.queryForObject("SELECT costo FROM articulos WHERE id = ?", BigDecimal.class, id);
    }

    private BigDecimal storedCostUsd(long id) {
        return jdbc.queryForObject("SELECT costo_usd FROM articulos WHERE id = ?", BigDecimal.class, id);
    }

    // ---------------------------------------------------------------- cost in dollars

    @Test
    void aDollarCostIsConvertedOnEveryReadAndNeverStoredInPesos() throws Exception {
        Fx f = fixture();
        rate("1500");

        JsonNode created = node(create(f.admin(), "Pantalla", 80000, null, 22.5).andExpect(status().isCreated()));
        long id = created.get("id").asLong();

        assertThat(created.get("costoUsd").decimalValue()).isEqualByComparingTo("22.5");
        assertThat(created.get("costo").decimalValue()).isEqualByComparingTo("33750");
        assertThat(storedCost(id)).isNull();
        assertThat(storedCostUsd(id)).isEqualByComparingTo("22.5");

        rate("1600.55"); // a new published day: the peso cost follows, rounded to cents (HALF_UP)
        assertThat(get(f.admin(), id).get("costo").decimalValue()).isEqualByComparingTo("36012.38");
        JsonNode list = node(authGet("/api/inventario", f.admin()).andExpect(status().isOk()));
        assertThat(list.at("/content/0/costo").decimalValue()).isEqualByComparingTo("36012.38");
    }

    @Test
    void withoutAnyRateTheDollarCostHasNoPesoCostAndNoSuggestion() throws Exception {
        Fx f = fixture();
        settings(f.admin(), null, 40);

        JsonNode a = get(f.admin(), createdId(f.admin(), "Sin tasa", 1000, null, 10));

        assertThat(a.get("costoUsd").decimalValue()).isEqualByComparingTo("10");
        assertThat(a.get("costo").isNull()).isTrue();
        assertThat(a.get("precioSugerido").isNull()).isTrue();
        assertThat(a.get("precioAtrasado").asBoolean()).isFalse();
    }

    @Test
    void theOwnRateWinsAndClearingItGoesBackToTheOfficialOne() throws Exception {
        Fx f = fixture();
        rate("1500");
        long id = createdId(f.admin(), "Pieza", 100000, null, 10);

        settings(f.admin(), 1000, null);
        assertThat(get(f.admin(), id).get("costo").decimalValue()).isEqualByComparingTo("10000");

        settings(f.admin(), null, null);
        assertThat(get(f.admin(), id).get("costo").decimalValue()).isEqualByComparingTo("15000");
    }

    @Test
    void aCostInPesosAndInDollarsAtTheSameTimeIsRefused() throws Exception {
        Fx f = fixture();
        create(f.admin(), "Doble", 1000, 500, 5).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("pesos o en dólares")));
        long id = createdId(f.admin(), "Uno", 1000, 500, null);
        put(f.admin(), id, body("Uno", 1000, 500, 5, true)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("pesos o en dólares")));

        assertThat(storedCost(id)).isEqualByComparingTo("500");
        assertThat(storedCostUsd(id)).isNull();
    }

    @Test
    void theDollarCostLimitsAreEnforced() throws Exception {
        Fx f = fixture();
        for (Object bad : new Object[] {-1, 10000, 10.123}) {
            create(f.admin(), "Mal", 1000, null, bad).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(containsString("costoUsd")));
        }
        assertThat(get(f.admin(), createdId(f.admin(), "Tope", 1000, null, 9999.99)).get("costoUsd").decimalValue())
                .isEqualByComparingTo("9999.99");
        JsonNode zero = get(f.admin(), createdId(f.admin(), "Cero", 1000, null, 0));
        assertThat(zero.get("costoUsd").decimalValue()).isEqualByComparingTo("0");
    }

    @Test
    void storingPesosClearsTheDollarsAndTheOtherWayAround() throws Exception {
        Fx f = fixture();
        rate("1500");
        long id = createdId(f.admin(), "Pieza", 100000, null, 10);

        put(f.admin(), id, body("Pieza", 100000, 700, null, true)).andExpect(status().isOk());
        assertThat(storedCost(id)).isEqualByComparingTo("700");
        assertThat(storedCostUsd(id)).isNull();
        JsonNode inPesos = get(f.admin(), id);
        assertThat(inPesos.get("costo").decimalValue()).isEqualByComparingTo("700");
        assertThat(inPesos.get("costoUsd").isNull()).isTrue();

        put(f.admin(), id, body("Pieza", 100000, null, 4, true)).andExpect(status().isOk());
        assertThat(storedCost(id)).isNull();
        assertThat(storedCostUsd(id)).isEqualByComparingTo("4");

        // Switching to pesos without a peso cost leaves the article without cost.
        put(f.admin(), id, body("Pieza", 100000, null, null, true)).andExpect(status().isOk());
        assertThat(storedCost(id)).isNull();
        assertThat(storedCostUsd(id)).isNull();
    }

    @Test
    void aPutWithoutCostoUsdKeepsTheDollarCostOfAnOldPage() throws Exception {
        Fx f = fixture();
        rate("1500");
        long inDollars = createdId(f.admin(), "En dólares", 100000, null, 10);

        // A page loaded before this release sends the pesos it read and does not know the dollar field.
        put(f.admin(), inDollars, body("En dólares", 120000, 15000, null, false)).andExpect(status().isOk());
        assertThat(storedCostUsd(inDollars)).isEqualByComparingTo("10");
        assertThat(storedCost(inDollars)).isNull();
        put(f.admin(), inDollars, body("En dólares", 120000, null, null, false)).andExpect(status().isOk());
        assertThat(storedCostUsd(inDollars)).isEqualByComparingTo("10");

        // An article in pesos behaves as before.
        long inPesos = createdId(f.admin(), "En pesos", 1000, 300, null);
        put(f.admin(), inPesos, body("En pesos", 1000, 450, null, false)).andExpect(status().isOk());
        assertThat(storedCost(inPesos)).isEqualByComparingTo("450");
        assertThat(storedCostUsd(inPesos)).isNull();
    }

    // ---------------------------------------------------------------- suggested price

    @Test
    void theSuggestionRoundsUpAndPriceBehindStartsBelowNinetyFivePercent() throws Exception {
        Fx f = fixture();
        rate("1500");
        settings(f.admin(), null, 40);
        // 22 us$ x 1500 = 33000 -> 46200; 95 % of it is 43890.
        long behind = createdId(f.admin(), "Atrasado", new BigDecimal("43889.99"), null, 22);
        long edge = createdId(f.admin(), "Justo", 43890, null, 22);
        long ahead = createdId(f.admin(), "Adelante", 50000, null, 22);

        JsonNode a = get(f.admin(), behind);
        assertThat(a.get("precioSugerido").decimalValue()).isEqualByComparingTo("46200");
        assertThat(a.get("precioAtrasado").asBoolean()).isTrue();
        assertThat(get(f.admin(), edge).get("precioAtrasado").asBoolean()).isFalse();
        assertThat(get(f.admin(), ahead).get("precioAtrasado").asBoolean()).isFalse();

        long pesos = createdId(f.admin(), "En pesos", 40000, new BigDecimal("32983.60"), null); // 46177.04 -> 46200
        assertThat(get(f.admin(), pesos).get("precioSugerido").decimalValue()).isEqualByComparingTo("46200");
    }

    @Test
    void thereIsNoSuggestionWithoutMarkupOrWithAZeroOrMissingCost() throws Exception {
        Fx f = fixture();
        rate("1500");
        long noMarkup = createdId(f.admin(), "Sin recargo", 100, 500, null);
        assertThat(get(f.admin(), noMarkup).get("precioSugerido").isNull()).isTrue();
        assertThat(get(f.admin(), noMarkup).get("precioAtrasado").asBoolean()).isFalse();

        settings(f.admin(), null, 0);
        long zero = createdId(f.admin(), "Costo cero", 0, 0, null);
        long none = createdId(f.admin(), "Sin costo", 0, null, null);
        assertThat(get(f.admin(), zero).get("precioSugerido").isNull()).isTrue();
        assertThat(get(f.admin(), none).get("precioSugerido").isNull()).isTrue();
        assertThat(get(f.admin(), noMarkup).get("precioSugerido").decimalValue()).isEqualByComparingTo("500");
    }

    @Test
    void aSuggestionTooBigForTheMoneyColumnIsDroppedNotCapped() throws Exception {
        Fx f = fixture();
        settings(f.admin(), null, 1000);
        long id = createdId(f.admin(), "Enorme", 1, new BigDecimal("99999999.99"), null);

        JsonNode a = get(f.admin(), id);

        assertThat(a.get("precioSugerido").isNull()).isTrue();
        assertThat(a.get("precioAtrasado").asBoolean()).isFalse();
    }

    // ---------------------------------------------------------------- employees

    @Test
    void anEmployeeNeverReceivesCostDollarSuggestionOrBehind() throws Exception {
        Fx f = fixture();
        rate("1500");
        settings(f.admin(), null, 40);
        long id = createdId(f.admin(), "Pieza", 100, null, 22);

        JsonNode one = get(f.employee(), id);
        JsonNode list = node(authGet("/api/inventario", f.employee()).andExpect(status().isOk()));
        JsonNode low = node(authGet("/api/inventario/stock-bajo", f.employee()).andExpect(status().isOk()));
        for (JsonNode a : new JsonNode[] {one, list.at("/content/0")}) {
            assertThat(a.get("costo").isNull()).isTrue();
            assertThat(a.get("costoUsd").isNull()).isTrue();
            assertThat(a.get("precioSugerido").isNull()).isTrue();
            assertThat(a.get("precioAtrasado").asBoolean()).isFalse();
        }
        assertThat(low.toString()).doesNotContain("33000");
    }

    @Test
    void whatAnEmployeeSendsAboutCostIsIgnoredAndTheStoredValuesAreKept() throws Exception {
        Fx f = fixture();
        rate("1500");
        long inDollars = createdId(f.admin(), "En dólares", 1000, null, 10);
        long inPesos = createdId(f.admin(), "En pesos", 1000, 300, null);

        // Create: nothing is stored.
        long made = idOf(authPost("/api/inventario", f.employee(), json(body("Del empleado", 1000, null, 9, true)))
                .andExpect(status().isCreated()));
        assertThat(storedCostUsd(made)).isNull();
        // Even a pair that would be a 400 for an ADMIN is just ignored.
        authPost("/api/inventario", f.employee(), json(body("Del empleado 2", 1000, 5, 9, true)))
                .andExpect(status().isCreated());

        // Update: the stored cost, in whichever currency, stays.
        put(f.employee(), inDollars, body("En dólares", 1000, 1, 99, true)).andExpect(status().isOk());
        put(f.employee(), inPesos, body("En pesos", 1000, 1, 99, true)).andExpect(status().isOk());
        put(f.employee(), inPesos, body("En pesos", 1000, null, null, true)).andExpect(status().isOk());

        assertThat(storedCostUsd(inDollars)).isEqualByComparingTo("10");
        assertThat(storedCost(inDollars)).isNull();
        assertThat(storedCost(inPesos)).isEqualByComparingTo("300");
        assertThat(storedCostUsd(inPesos)).isNull();
    }

    // ---------------------------------------------------------------- snapshot in used parts

    private long repair(String token) throws Exception {
        return node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "116" + (int) (Math.random() * 900000 + 100000),
                "equipoMarca", "Motorola", "equipoModelo", "G60", "descripcionProblema", "no carga")))
                .andExpect(status().isCreated())).at("/reparacion/id").asLong();
    }

    private long link(String token, long repairId, long articleId) throws Exception {
        return idOf(authPost("/api/repuestos", token, json(Map.of(
                "nombre", "Parte", "precio", 1000, "reparacionId", repairId, "cantidad", 1,
                "articuloId", articleId))).andExpect(status().isCreated()));
    }

    private BigDecimal partCost(String token, long partId) throws Exception {
        return node(authGet("/api/repuestos/" + partId, token).andExpect(status().isOk())).get("costo").decimalValue();
    }

    @Test
    void aLinkedPartKeepsTheCostInPesosOfThatDayWhateverTheRateDoesLater() throws Exception {
        Fx f = fixture();
        rate("1500");
        long art = createdId(f.admin(), "Pieza", 100000, null, 10);
        long repairId = repair(f.admin());

        long part = link(f.admin(), repairId, art);
        assertThat(partCost(f.admin(), part)).isEqualByComparingTo("15000");

        rate("1800");
        settings(f.admin(), 2000, null);

        assertThat(partCost(f.admin(), part)).isEqualByComparingTo("15000");
        assertThat(get(f.admin(), art).get("costo").decimalValue()).isEqualByComparingTo("20000"); // the article moves
        long later = link(f.admin(), repairId, art);
        assertThat(partCost(f.admin(), later)).isEqualByComparingTo("20000");
    }

    @Test
    void anEmployeeLinkingADollarArticleStoresTheConvertedCostWithoutSeeingIt() throws Exception {
        Fx f = fixture();
        rate("1500");
        long art = createdId(f.admin(), "Pieza", 100000, null, 10);

        long part = link(f.employee(), repair(f.admin()), art);

        assertThat(partCost(f.admin(), part)).isEqualByComparingTo("15000");
        assertThat(node(authGet("/api/repuestos/" + part, f.employee())).get("costo").isNull()).isTrue();
    }

    @Test
    void theCostSuggestedForAPartWithoutCostIsTheEffectiveCostInPesos() throws Exception {
        Fx f = fixture();
        rate("1500");
        long art = createdId(f.admin(), "Pieza", 100000, null, 10);
        long repairId = repair(f.admin());
        long part = link(f.admin(), repairId, art);
        jdbc.update("UPDATE repuestos SET costo = NULL WHERE id = ?", part);

        JsonNode missing = node(authGet("/api/reparaciones/" + repairId, f.admin()).andExpect(status().isOk()))
                .at("/ganancia/repuestosSinCosto");

        assertThat(missing.get(0).get("costoSugerido").decimalValue()).isEqualByComparingTo("15000");
    }

    // ---------------------------------------------------------------- price behind list

    private List<String> behindNames(String token, String query) throws Exception {
        JsonNode list = node(authGet("/api/inventario/precios-atrasados" + query, token).andExpect(status().isOk()));
        List<String> names = new ArrayList<>();
        list.forEach(n -> names.add(n.get("nombre").asText()));
        return names;
    }

    @Test
    void theBehindListIsForAdminsOnlyAndShowsEveryActiveArticleBehind() throws Exception {
        Fx f = fixture();
        rate("1500");
        settings(f.admin(), null, 40);
        createdId(f.admin(), "Casi ok", 43000, null, 22);       // 46200 suggested, 93 %: behind
        createdId(f.admin(), "Muy atrasado", 10000, null, 22);  // 22 %: behind, the most
        createdId(f.admin(), "Al día", 46200, 33000, null);
        createdId(f.admin(), "Sin costo", 0, null, null);
        long archived = createdId(f.admin(), "Archivado", 10, 33000, null);
        authPost("/api/inventario/" + archived + "/archivo", f.admin(), "{}").andExpect(status().isOk());
        authGet("/api/inventario/" + archived, f.admin()).andExpect(status().isOk());

        assertThat(behindNames(f.admin(), "")).containsExactly("Muy atrasado", "Casi ok");
        authGet("/api/inventario/precios-atrasados", f.employee()).andExpect(status().isForbidden());

        JsonNode first = node(authGet("/api/inventario/precios-atrasados", f.admin()).andExpect(status().isOk())).get(0);
        assertThat(first.get("precioAtrasado").asBoolean()).isTrue();
        assertThat(first.get("precioSugerido").decimalValue()).isEqualByComparingTo("46200");
        assertThat(first.get("costo").decimalValue()).isEqualByComparingTo("33000");
    }

    @Test
    void theBehindListSearchesByNameAndSkuAndIsEmptyWithoutAMarkup() throws Exception {
        Fx f = fixture();
        rate("1500");
        createdId(f.admin(), "Pantalla Samsung", 1000, 33000, null);
        Map<String, Object> withSku = body("Batería", 1000, 33000, null, false);
        withSku.put("sku", "BAT-77");
        authPost("/api/inventario", f.admin(), json(withSku)).andExpect(status().isCreated());

        assertThat(behindNames(f.admin(), "")).isEmpty(); // no markup yet: nothing to compare with

        settings(f.admin(), null, 40);
        assertThat(behindNames(f.admin(), "")).containsExactlyInAnyOrder("Pantalla Samsung", "Batería");
        assertThat(behindNames(f.admin(), "?q=pantalla")).containsExactly("Pantalla Samsung");
        assertThat(behindNames(f.admin(), "?q=bat-77")).containsExactly("Batería");
        assertThat(behindNames(f.admin(), "?q=nada")).isEmpty();
    }

    @Test
    void theBehindListNeverShowsAnotherWorkshopsArticles() throws Exception {
        Fx a = fixture();
        Fx b = fixture();
        rate("1500");
        settings(a.admin(), null, 40);
        settings(b.admin(), null, 40);
        createdId(a.admin(), "De A", 10, 33000, null);

        assertThat(behindNames(a.admin(), "")).containsExactly("De A");
        assertThat(behindNames(b.admin(), "")).isEmpty();
    }
}
