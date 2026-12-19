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

/** Cancelling an order requires stating the revision charge, which becomes the final price. */
class CancelacionCargoRevisionTests extends IntegrationTestBase {

    private static final String MESSAGE = "Para cancelar la reparación indicá cuánto le cobrás por la revisión (puede ser 0).";

    private record Fx(String token, long repairId) { }

    private Fx fixture(int estimate, Integer deposit) throws Exception {
        String u = UUID.randomUUID().toString();
        String token = registrar("Taller Cancel " + u, "cancel-" + u + "@test.com");
        long id = node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "116800", "equipoMarca", "Motorola",
                "equipoModelo", "G60", "descripcionProblema", "no carga", "precioEstimado", estimate)))
                .andExpect(status().isCreated())).at("/reparacion/id").asLong();
        if (deposit != null) {
            authPost("/api/reparaciones/" + id + "/cobros", token, json(Map.of("monto", deposit, "metodo", "EFECTIVO")))
                    .andExpect(status().isCreated());
        }
        return new Fx(token, id);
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

    private void assertMissingCharge(ResultActions r) throws Exception {
        JsonNode body = node(r.andExpect(status().isConflict()));
        assertThat(body.get("code").asText()).isEqualTo("PRECIO_FINAL_REQUERIDO");
        assertThat(body.get("message").asText()).isEqualTo(MESSAGE);
    }

    private void cobro(Fx f, int monto, int expectedStatus) throws Exception {
        authPost("/api/reparaciones/" + f.repairId() + "/cobros", f.token(),
                json(Map.of("monto", monto, "metodo", "EFECTIVO"))).andExpect(status().is(expectedStatus));
    }

    @Test
    void cancellingWithoutTheRevisionChargeIsRejectedAndLeavesTheOrderOpen() throws Exception {
        Fx f = fixture(20000, 5000);
        assertMissingCharge(patch(f, Map.of("estado", "CANCELADO")));
        assertThat(detail(f).get("estado").asText()).isEqualTo("INGRESADO");
    }

    @Test
    void cancellingWithZeroChargeLeavesNothingOwed() throws Exception {
        Fx f = fixture(20000, null);
        JsonNode r = node(patch(f, Map.of("estado", "CANCELADO", "precioFinal", 0)).andExpect(status().isOk()));
        assertThat(r.get("total").decimalValue()).isEqualByComparingTo("0");
        assertThat(r.get("saldo").decimalValue()).isEqualByComparingTo("0");
    }

    @Test
    void chargeEqualToTheDepositClearsTheDebtAndRejectsNewCobros() throws Exception {
        Fx f = fixture(20000, 5000);
        JsonNode r = node(patch(f, Map.of("estado", "CANCELADO", "precioFinal", 5000)).andExpect(status().isOk()));
        assertThat(r.get("saldo").decimalValue()).isEqualByComparingTo("0");
        assertThat(r.get("precioFinal").decimalValue()).isEqualByComparingTo("5000");
        assertError(authPost("/api/reparaciones/" + f.repairId() + "/cobros", f.token(),
                json(Map.of("monto", 1000, "metodo", "EFECTIVO"))), 409, "COBRO_SUPERA_SALDO");
    }

    @Test
    void chargeAboveTheDepositLeavesOnlyTheRemainderOwed() throws Exception {
        Fx f = fixture(20000, 5000);
        JsonNode r = node(patch(f, Map.of("estado", "CANCELADO", "precioFinal", 8000)).andExpect(status().isOk()));
        assertThat(r.get("saldo").decimalValue()).isEqualByComparingTo("3000");
        cobro(f, 3000, 201);
        assertThat(detail(f).get("saldo").decimalValue()).isEqualByComparingTo("0");
    }

    @Test
    void chargeBelowWhatWasAlreadyCollectedIsRejected() throws Exception {
        Fx f = fixture(20000, 5000);
        assertError(patch(f, Map.of("estado", "CANCELADO", "precioFinal", 2000)), 409, "TOTAL_MENOR_QUE_COBRADO");
        assertThat(detail(f).get("estado").asText()).isEqualTo("INGRESADO");
    }

    @Test
    void fullEditEnforcesTheSameRules() throws Exception {
        Fx f = fixture(20000, 5000);
        assertMissingCharge(put(f, Map.of("estado", "CANCELADO")));
        assertError(put(f, Map.of("estado", "CANCELADO", "precioFinal", 2000)), 409, "TOTAL_MENOR_QUE_COBRADO");
        assertThat(detail(f).get("estado").asText()).isEqualTo("INGRESADO");

        JsonNode r = node(put(f, Map.of("estado", "CANCELADO", "precioFinal", 8000)).andExpect(status().isOk()));
        assertThat(r.get("estado").asText()).isEqualTo("CANCELADO");
        assertThat(r.get("saldo").decimalValue()).isEqualByComparingTo("3000");
    }

    @Test
    void fullEditAcceptsZeroCharge() throws Exception {
        Fx f = fixture(20000, null);
        JsonNode r = node(put(f, Map.of("estado", "CANCELADO", "precioFinal", 0)).andExpect(status().isOk()));
        assertThat(r.get("saldo").decimalValue()).isEqualByComparingTo("0");
    }

    @Test
    void cancellingAnAlreadyCancelledOrderWithoutPriceStaysIdempotent() throws Exception {
        Fx f = fixture(20000, 5000);
        patch(f, Map.of("estado", "CANCELADO", "precioFinal", 5000)).andExpect(status().isOk());
        JsonNode r = node(patch(f, Map.of("estado", "CANCELADO")).andExpect(status().isOk()));
        assertThat(r.get("estado").asText()).isEqualTo("CANCELADO");
        assertThat(r.get("precioFinal").decimalValue()).isEqualByComparingTo("5000");
    }

    private void repuesto(Fx f, int precio) throws Exception {
        authPost("/api/repuestos", f.token(), json(Map.of(
                "nombre", "Modulo", "precio", precio, "reparacionId", f.repairId())))
                .andExpect(status().isCreated());
    }

    @Test
    void cancelledOrderOwesOnlyTheRevisionChargeNotTheParts() throws Exception {
        Fx f = fixture(20000, 5000);
        repuesto(f, 15000);
        JsonNode r = node(patch(f, Map.of("estado", "CANCELADO", "precioFinal", 5000)).andExpect(status().isOk()));
        assertThat(r.get("total").decimalValue()).isEqualByComparingTo("5000");
        assertThat(r.get("saldo").decimalValue()).isEqualByComparingTo("0");
        assertThat(r.get("excedente").decimalValue()).isEqualByComparingTo("0");
        assertError(authPost("/api/reparaciones/" + f.repairId() + "/cobros", f.token(),
                json(Map.of("monto", 1000, "metodo", "EFECTIVO"))), 409, "COBRO_SUPERA_SALDO");
    }

    @Test
    void partsDoNotCountWhenCheckingTheChargeAgainstWhatWasCollected() throws Exception {
        Fx f = fixture(20000, 5000);
        repuesto(f, 15000);
        assertError(patch(f, Map.of("estado", "CANCELADO", "precioFinal", 0)), 409, "TOTAL_MENOR_QUE_COBRADO");
        assertError(put(f, Map.of("estado", "CANCELADO", "precioFinal", 0)), 409, "TOTAL_MENOR_QUE_COBRADO");
        assertThat(detail(f).get("estado").asText()).isEqualTo("INGRESADO");
    }

    @Test
    void cancelledTotalExcludesThePartsEvenWithAHigherCharge() throws Exception {
        Fx f = fixture(20000, 5000);
        repuesto(f, 15000);
        JsonNode r = node(patch(f, Map.of("estado", "CANCELADO", "precioFinal", 20000)).andExpect(status().isOk()));
        assertThat(r.get("total").decimalValue()).isEqualByComparingTo("20000");
        assertThat(r.get("saldo").decimalValue()).isEqualByComparingTo("15000");
    }

    @Test
    void abandonedOrderStillAddsThePartsToTheTotal() throws Exception {
        Fx f = fixture(20000, null);
        repuesto(f, 15000);
        patch(f, Map.of("estado", "EN_PROCESO")).andExpect(status().isOk());
        patch(f, Map.of("estado", "COMPLETADO")).andExpect(status().isOk());
        JsonNode r = node(patch(f, Map.of("estado", "ABANDONADO", "precioFinal", 4000)).andExpect(status().isOk()));
        assertThat(r.get("total").decimalValue()).isEqualByComparingTo("19000");
    }

    @Test
    void fullEditWithoutChargeAsksForTheChargeEvenWhenMoreWasCollectedThanTheEstimate() throws Exception {
        Fx f = fixture(20000, null);
        repuesto(f, 15000);
        cobro(f, 25000, 201);
        assertMissingCharge(put(f, Map.of("estado", "CANCELADO")));
        assertThat(detail(f).get("estado").asText()).isEqualTo("INGRESADO");
    }

    @Test
    void digitalSummaryOfACancelledOrderShowsOnlyTheRevisionCharge() throws Exception {
        Fx f = fixture(20000, 5000);
        repuesto(f, 15000);
        patch(f, Map.of("estado", "CANCELADO", "precioFinal", 5000)).andExpect(status().isOk());
        JsonNode resumen = node(authGet("/api/reparaciones/" + f.repairId() + "/resumen-digital", f.token())
                .andExpect(status().isOk()));
        assertThat(resumen.at("/detalle/items").size()).isZero();
        assertThat(resumen.at("/detalle/manoDeObra").decimalValue()).isEqualByComparingTo("5000");
        assertThat(resumen.at("/detalle/totalRepuestos").decimalValue()).isEqualByComparingTo("0");
        assertThat(resumen.at("/importes/total").decimalValue()).isEqualByComparingTo("5000");
        assertThat(resumen.at("/importes/saldo").decimalValue()).isEqualByComparingTo("0");
    }
}
