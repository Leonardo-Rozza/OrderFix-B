package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What was paid can be said when the stock comes in, together with the sale price that goes with it. */
class CostoAlReponerTests extends IntegrationTestBase {

    @Autowired private JdbcTemplate jdbc;

    private String taller(Integer recargo) throws Exception {
        String u = UUID.randomUUID().toString();
        String t = registrar("Taller " + u, "reponer-" + u + "@test.com");
        activarPro(t);
        jdbc.update("UPDATE talleres SET recargo = ?, dolar_propio = 1500, dolar_propio_fecha = CURRENT_DATE WHERE id = ?",
                recargo, tallerIdFromToken(t));
        return t;
    }

    private long funda(String t) throws Exception {
        return idOf(authPost("/api/inventario", t, json(Map.of("nombre", "Funda", "precio", 7000, "costo", 5000, "stock", 3)))
                .andExpect(status().isCreated()));
    }

    private JsonNode sumar(String t, long id, Map<String, Object> datos) throws Exception {
        Map<String, Object> body = new HashMap<>(datos);
        body.putIfAbsent("delta", 10);
        return node(authPost("/api/inventario/" + id + "/ajuste", t, json(body)).andExpect(status().isOk()));
    }

    @Test
    void theNewCostIsStoredAndThePriceOnlyIfAsked() throws Exception {
        String t = taller(40);
        long id = funda(t);
        JsonNode solo = sumar(t, id, Map.of("costo", 5500));
        assertThat(solo.get("stock").asInt()).isEqualTo(13);
        assertThat(solo.get("costo").decimalValue()).isEqualByComparingTo("5500");
        assertThat(solo.get("precio").decimalValue()).isEqualByComparingTo("7000");

        JsonNode conPrecio = sumar(t, id, Map.of("costo", 6000, "cambiarPrecio", true));
        assertThat(conPrecio.get("precio").decimalValue()).isEqualByComparingTo("8400");
    }

    @Test
    void theSuggestedPriceNeverLowersTheOneTheWorkshopHas() throws Exception {
        String t = taller(40);
        long id = idOf(authPost("/api/inventario", t, json(Map.of("nombre", "Funda", "precio", 6000, "costo", 2500, "stock", 12)))
                .andExpect(status().isCreated()));
        JsonNode a = sumar(t, id, Map.of("costo", 3000, "cambiarPrecio", true)); // suggested: 4200
        assertThat(a.get("costo").decimalValue()).isEqualByComparingTo("3000");
        assertThat(a.get("precio").decimalValue()).isEqualByComparingTo("6000");
    }

    @Test
    void onlyTheOwnerChangesASalePrice() throws Exception {
        String t = taller(40);
        long id = funda(t);
        String email = "precio-" + UUID.randomUUID() + "@test.com";
        authPost("/api/usuarios", t, json(Map.of("username", "Empleado", "email", email, "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail(email);
        String empleado = login(email, "secret123");

        JsonNode error = node(authPut("/api/inventario/" + id, empleado, json(Map.of("nombre", "Otra", "precio", 9000)))
                .andExpect(status().isBadRequest()));
        assertThat(error.get("code").asText()).isEqualTo("PRECIO_SOLO_TITULAR");
        authPut("/api/inventario/" + id, empleado, json(Map.of("nombre", "Funda lisa", "precio", 7000))).andExpect(status().isOk());
        sumar(empleado, id, Map.of("costo", 6000, "cambiarPrecio", true));

        JsonNode a = node(authGet("/api/inventario/" + id, t));
        assertThat(a.get("nombre").asText()).isEqualTo("Funda lisa");
        assertThat(a.get("stock").asInt()).isEqualTo(13);
        assertThat(a.get("precio").decimalValue()).isEqualByComparingTo("7000");
        assertThat(a.get("costo").decimalValue()).isEqualByComparingTo("5000");
        assertThat(node(authPut("/api/inventario/" + id, t, json(Map.of("nombre", "Funda", "precio", 9000, "costo", 5000)))
                .andExpect(status().isOk())).get("precio").decimalValue()).isEqualByComparingTo("9000");
    }

    @Test
    void withoutACostNothingElseChanges() throws Exception {
        String t = taller(40);
        JsonNode a = sumar(t, funda(t), Map.of("cambiarPrecio", true));
        assertThat(a.get("stock").asInt()).isEqualTo(13);
        assertThat(a.get("costo").decimalValue()).isEqualByComparingTo("5000");
        assertThat(a.get("precio").decimalValue()).isEqualByComparingTo("7000");
    }

    @Test
    void aCostInDollarsReplacesTheOneInPesos() throws Exception {
        String t = taller(40);
        JsonNode a = sumar(t, funda(t), Map.of("costoUsd", 4, "cambiarPrecio", true));
        assertThat(a.get("costoUsd").decimalValue()).isEqualByComparingTo("4");
        assertThat(a.get("costo").decimalValue()).isEqualByComparingTo("6000");
        assertThat(a.get("precio").decimalValue()).isEqualByComparingTo("8400");
    }

    @Test
    void withoutAMarkupThePriceStays() throws Exception {
        String t = taller(null);
        JsonNode a = sumar(t, funda(t), Map.of("costo", 6000, "cambiarPrecio", true));
        assertThat(a.get("costo").decimalValue()).isEqualByComparingTo("6000");
        assertThat(a.get("precio").decimalValue()).isEqualByComparingTo("7000");
    }

    @Test
    void aCostOnlyGoesWithStockThatComesInAndInOneCurrency() throws Exception {
        String t = taller(40);
        long id = funda(t);
        for (Map<String, Object> malo : java.util.List.<Map<String, Object>>of(Map.of("delta", -1, "costo", 5500),
                Map.of("delta", 1, "costo", 5500, "costoUsd", 4), Map.of("delta", 1, "costo", 0), Map.of("delta", 1, "costo", -5))) {
            authPost("/api/inventario/" + id + "/ajuste", t, json(malo)).andExpect(status().isBadRequest());
        }
        assertThat(node(authGet("/api/inventario/" + id, t)).get("stock").asInt()).isEqualTo(3);
    }
}
