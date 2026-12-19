package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Marking an order as abandoned requires confirming the final price in the same request. */
class AbandonoPrecioFinalTests extends IntegrationTestBase {

    private static final String MESSAGE = "Para marcar la reparación como abandonada confirmá el precio final (puede ser 0).";

    private record Fx(String token, long repairId) { }

    /** Order with the given estimate and optional deposit, moved to {@code estado} through legal transitions. */
    private Fx fixture(int estimate, Integer deposit, String... path) throws Exception {
        String u = UUID.randomUUID().toString();
        String token = registrar("Taller Abandono " + u, "abandono-" + u + "@test.com");
        long id = node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "116800", "equipoMarca", "Motorola",
                "equipoModelo", "G60", "descripcionProblema", "no carga", "precioEstimado", estimate)))
                .andExpect(status().isCreated())).at("/reparacion/id").asLong();
        if (deposit != null) {
            authPost("/api/reparaciones/" + id + "/cobros", token, json(Map.of("monto", deposit, "metodo", "EFECTIVO")))
                    .andExpect(status().isCreated());
        }
        Fx f = new Fx(token, id);
        for (String e : path) {
            authPatch("/api/reparaciones/" + id + "/estado", token, json(Map.of("estado", e))).andExpect(status().isOk());
        }
        return f;
    }

    private Fx completed(int estimate, Integer deposit) throws Exception {
        return fixture(estimate, deposit, "EN_PROCESO", "COMPLETADO");
    }

    private Fx unrepaired(int estimate, Integer deposit) throws Exception {
        return fixture(estimate, deposit, "EN_PROCESO", "LISTO_SIN_REPARAR");
    }

    private JsonNode detail(Fx f) throws Exception {
        return node(authGet("/api/reparaciones/" + f.repairId(), f.token()).andExpect(status().isOk()));
    }

    private ResultActions patch(Fx f, Map<String, Object> body) throws Exception {
        return authPatch("/api/reparaciones/" + f.repairId() + "/estado", f.token(), json(body));
    }

    private ResultActions put(Fx f, Map<String, Object> overrides) throws Exception {
        JsonNode actual = detail(f);
        Map<String, Object> body = new HashMap<>();
        body.put("equipoId", actual.get("equipoId").asLong());
        body.put("descripcionProblema", actual.get("descripcionProblema").asText());
        body.put("precioEstimado", actual.get("precioEstimado").asInt());
        body.putAll(overrides);
        return authPut("/api/reparaciones/" + f.repairId(), f.token(), json(body));
    }

    private void assertError(ResultActions r, int status, String code) throws Exception {
        JsonNode body = node(r.andExpect(status().is(status)));
        assertThat(body.get("code").asText()).isEqualTo(code);
    }

    private void assertMissingPrice(ResultActions r) throws Exception {
        JsonNode body = node(r.andExpect(status().isConflict()));
        assertThat(body.get("code").asText()).isEqualTo("PRECIO_FINAL_REQUERIDO");
        assertThat(body.get("message").asText()).isEqualTo(MESSAGE);
    }

    private void cobro(Fx f, int monto, int expectedStatus) throws Exception {
        authPost("/api/reparaciones/" + f.repairId() + "/cobros", f.token(),
                json(Map.of("monto", monto, "metodo", "EFECTIVO"))).andExpect(status().is(expectedStatus));
    }

    @Test
    void abandoningFromCompletedWithoutPriceIsRejectedAndLeavesTheOrderCompleted() throws Exception {
        Fx f = completed(30000, null);
        assertMissingPrice(patch(f, Map.of("estado", "ABANDONADO")));
        assertThat(detail(f).get("estado").asText()).isEqualTo("COMPLETADO");
    }

    @Test
    void abandoningFromCompletedWithTheRepairPriceKeepsTheDebtAndAcceptsALaterPayment() throws Exception {
        Fx f = completed(30000, null);
        JsonNode r = node(patch(f, Map.of("estado", "ABANDONADO", "precioFinal", 30000)).andExpect(status().isOk()));
        assertThat(r.get("estado").asText()).isEqualTo("ABANDONADO");
        assertThat(r.get("saldo").decimalValue()).isEqualByComparingTo("30000");
        cobro(f, 30000, 201);
        assertThat(detail(f).get("saldo").decimalValue()).isEqualByComparingTo("0");
    }

    @Test
    void abandoningFromUnrepairedWithPriceEqualToTheDepositLeavesNothingOwed() throws Exception {
        Fx f = unrepaired(20000, 5000);
        JsonNode r = node(patch(f, Map.of("estado", "ABANDONADO", "precioFinal", 5000)).andExpect(status().isOk()));
        assertThat(r.get("saldo").decimalValue()).isEqualByComparingTo("0");
    }

    @Test
    void abandoningFromUnrepairedWithoutPriceIsRejected() throws Exception {
        Fx f = unrepaired(20000, 5000);
        assertMissingPrice(patch(f, Map.of("estado", "ABANDONADO")));
        assertThat(detail(f).get("estado").asText()).isEqualTo("LISTO_SIN_REPARAR");
    }

    @Test
    void priceBelowWhatWasAlreadyCollectedIsRejected() throws Exception {
        Fx f = unrepaired(20000, 5000);
        assertError(patch(f, Map.of("estado", "ABANDONADO", "precioFinal", 2000)), 409, "TOTAL_MENOR_QUE_COBRADO");
        assertThat(detail(f).get("estado").asText()).isEqualTo("LISTO_SIN_REPARAR");
    }

    @Test
    void zeroIsAValidPrice() throws Exception {
        Fx f = completed(30000, null);
        JsonNode r = node(patch(f, Map.of("estado", "ABANDONADO", "precioFinal", 0)).andExpect(status().isOk()));
        assertThat(r.get("saldo").decimalValue()).isEqualByComparingTo("0");
    }

    @Test
    void fullEditEnforcesTheSameRules() throws Exception {
        Fx f = unrepaired(20000, 5000);
        assertMissingPrice(put(f, Map.of("estado", "ABANDONADO")));
        assertError(put(f, Map.of("estado", "ABANDONADO", "precioFinal", 2000)), 409, "TOTAL_MENOR_QUE_COBRADO");
        assertThat(detail(f).get("estado").asText()).isEqualTo("LISTO_SIN_REPARAR");

        JsonNode r = node(put(f, Map.of("estado", "ABANDONADO", "precioFinal", 8000)).andExpect(status().isOk()));
        assertThat(r.get("estado").asText()).isEqualTo("ABANDONADO");
        assertThat(r.get("saldo").decimalValue()).isEqualByComparingTo("3000");
    }

    @Test
    void abandoningAnAlreadyAbandonedOrderWithoutPriceStaysIdempotent() throws Exception {
        Fx f = completed(30000, null);
        patch(f, Map.of("estado", "ABANDONADO", "precioFinal", 30000)).andExpect(status().isOk());
        JsonNode r = node(patch(f, Map.of("estado", "ABANDONADO")).andExpect(status().isOk()));
        assertThat(r.get("estado").asText()).isEqualTo("ABANDONADO");
        assertThat(r.get("precioFinal").decimalValue()).isEqualByComparingTo("30000");
    }

    @Test
    void aStoredPriceIsNotEnoughTheCloseMustConfirmIt() throws Exception {
        Fx f = completed(30000, null);
        put(f, Map.of("precioFinal", 30000)).andExpect(status().isOk());
        assertMissingPrice(patch(f, Map.of("estado", "ABANDONADO")));
        assertThat(detail(f).get("estado").asText()).isEqualTo("COMPLETADO");
    }
}
