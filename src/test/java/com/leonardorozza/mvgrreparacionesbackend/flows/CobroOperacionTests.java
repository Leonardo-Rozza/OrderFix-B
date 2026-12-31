package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CobroOperacionTests extends IntegrationTestBase {

    @Test
    void lostResponseRetryReturnsSameChargeBeforeCheckingTheNowExhaustedBalance() throws Exception {
        String token = workshop("replay");
        long repair = repair(token);
        var request = payment(UUID.randomUUID());
        request.put("monto", 1000);
        JsonNode original = create(token, repair, request);
        JsonNode replay = create(token, repair, request);
        assertSameCharge(replay, original);
        assertLedger(token, repair, 1, 1000);
    }

    @Test
    void canonicalAmountAndReferenceReplayWithoutDuplicatingPartialCharge() throws Exception {
        String token = workshop("canonical");
        long repair = repair(token);
        var request = payment(UUID.randomUUID());
        request.put("referencia", "  OP-1  ");
        request.put("observaciones", "Seña interna");
        JsonNode original = create(token, repair, request);
        request.put("monto", new BigDecimal("200.00"));
        request.put("referencia", "OP-1");
        assertSameCharge(create(token, repair, request), original);
        assertLedger(token, repair, 1, 200);
    }

    @Test
    void blanksDoNotMakeAnotherChargeButOtherObservationsDo() throws Exception {
        String token = workshop("blank");
        long repair = repair(token);
        var request = payment(UUID.randomUUID());
        request.put("referencia", "   ");
        request.put("observaciones", "  Nota  ");
        JsonNode original = create(token, repair, request);
        request.remove("referencia");
        assertSameCharge(create(token, repair, request), original);
        request.put("observaciones", "Nota");
        assertSameCharge(create(token, repair, request), original);
        request.put("observaciones", "Otra nota");
        JsonNode error = node(authPost(path(repair), token, json(request))
                .andExpect(status().isConflict()));
        assertThat(error.get("code").asText()).isEqualTo("COBRO_OPERACION_CONFLICTO");
        assertLedger(token, repair, 1, 200);
    }

    @Test
    void nullObservationsReplayButEmptyTextRemainsADifferentPayload() throws Exception {
        String token = workshop("null-observations");
        long repair = repair(token);
        var request = payment(UUID.randomUUID());
        JsonNode original = create(token, repair, request);
        request.put("observaciones", null);
        assertSameCharge(create(token, repair, request), original);
        request.put("observaciones", "");
        JsonNode error = node(authPost(path(repair), token, json(request))
                .andExpect(status().isConflict()));
        assertThat(error.get("code").asText()).isEqualTo("COBRO_OPERACION_CONFLICTO");
        assertLedger(token, repair, 1, 200);
    }

    @Test
    void mismatchingPayloadNeverMutatesOrInsertsAnotherCharge() throws Exception {
        String token = workshop("mismatch");
        long repair = repair(token);
        var original = payment(UUID.randomUUID());
        create(token, repair, original);
        for (var change : Map.<String, Object>of("monto", 201, "metodo", "TRANSFERENCIA",
                "referencia", "other", "observaciones", "new note").entrySet()) {
            var changed = new LinkedHashMap<>(original);
            changed.put(change.getKey(), change.getValue());
            JsonNode error = node(authPost(path(repair), token, json(changed))
                    .andExpect(status().isConflict()));
            assertThat(error.get("code").asText()).isEqualTo("COBRO_OPERACION_CONFLICTO");
        }
        assertLedger(token, repair, 1, 200);
    }

    @Test
    void annulledReplayReturnsTheSameAnnulledMovementWithoutResurrection() throws Exception {
        String token = workshop("annulled");
        long repair = repair(token);
        var request = payment(UUID.randomUUID());
        long id = create(token, repair, request).get("id").asLong();
        JsonNode annulled = node(authPost(path(repair) + "/" + id + "/anulacion", token,
                json(Map.of("motivo", "Carga incorrecta"))).andExpect(status().isOk()));
        assertSameCharge(create(token, repair, request), annulled);
        assertLedger(token, repair, 1, 0);
    }

    @Test
    void distinctKeysAndLegacyRequestsAllowGenuinelyEqualPayments() throws Exception {
        String token = workshop("distinct");
        long repair = repair(token);
        long first = create(token, repair, payment(UUID.randomUUID())).get("id").asLong();
        long second = create(token, repair, payment(UUID.randomUUID())).get("id").asLong();
        assertThat(second).isNotEqualTo(first);
        var legacy = payment(UUID.randomUUID());
        legacy.remove("operacionId");
        long legacyFirst = create(token, repair, legacy).get("id").asLong();
        legacy.put("operacionId", null);
        assertThat(create(token, repair, legacy).get("id").asLong()).isNotEqualTo(legacyFirst);
        assertLedger(token, repair, 4, 800);
    }

    @Test
    void operationIdentityIsScopedToAuthorizedWorkshopAndRepair() throws Exception {
        String owner = workshop("owner");
        String other = workshop("other");
        long firstRepair = repair(owner);
        long secondRepair = repair(owner);
        long foreignRepair = repair(other);
        var request = payment(UUID.randomUUID());
        long first = create(owner, firstRepair, request).get("id").asLong();
        assertThat(create(owner, secondRepair, request).get("id").asLong()).isNotEqualTo(first);
        assertThat(create(other, foreignRepair, request).get("id").asLong()).isNotEqualTo(first);
        authPost(path(firstRepair), other, json(request)).andExpect(status().isNotFound());
        assertLedger(owner, firstRepair, 1, 200);
    }

    @Test
    void rejectedFreshOperationCanBeCorrectedWithoutChangingItsKey() throws Exception {
        String token = workshop("balance");
        long repair = repair(token);
        var request = payment(UUID.randomUUID());
        request.put("monto", 1001);
        JsonNode error = node(authPost(path(repair), token, json(request))
                .andExpect(status().isConflict()));
        assertThat(error.get("code").asText()).isEqualTo("COBRO_SUPERA_SALDO");
        request.put("monto", 200);
        create(token, repair, request);
        assertLedger(token, repair, 1, 200);
    }

    @Test
    void malformedIdentityIsRejectedBeforeCreatingACharge() throws Exception {
        String token = workshop("invalid");
        long repair = repair(token);
        var request = payment(UUID.randomUUID());
        request.put("operacionId", "not-a-uuid");
        authPost(path(repair), token, json(request)).andExpect(status().isBadRequest());
        assertLedger(token, repair, 0, 0);
    }

    private String workshop(String suffix) throws Exception {
        String token = registrar("Taller Operación " + suffix, "operation-" + suffix + "@test.com");
        activarPro(token);
        return token;
    }

    private long repair(String token) throws Exception {
        return node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", "Ana", "clienteTelefono", "118809",
                "equipoMarca", "Nokia", "equipoModelo", "G50",
                "descripcionProblema", "Pantalla", "precioEstimado", 1000)))
                .andExpect(status().isCreated())).at("/reparacion/id").asLong();
    }

    private Map<String, Object> payment(UUID operation) {
        var request = new LinkedHashMap<String, Object>();
        request.put("monto", 200);
        request.put("metodo", "EFECTIVO");
        request.put("operacionId", operation.toString());
        return request;
    }

    private JsonNode create(String token, long repair, Map<String, Object> request) throws Exception {
        return node(authPost(path(repair), token, json(request)).andExpect(status().isCreated()));
    }

    private void assertLedger(String token, long repair, int count, int collected) throws Exception {
        JsonNode ledger = node(authGet(path(repair), token).andExpect(status().isOk()));
        assertThat(ledger.get("cobros")).hasSize(count);
        assertThat(ledger.get("cobrado").decimalValue()).isEqualByComparingTo(BigDecimal.valueOf(collected));
        assertThat(ledger.get("saldo").decimalValue()).isEqualByComparingTo(BigDecimal.valueOf(1000 - collected));
    }

    private void assertSameCharge(JsonNode actual, JsonNode expected) {
        assertThat(actual.get("monto").decimalValue())
                .isEqualByComparingTo(expected.get("monto").decimalValue());
        ObjectNode actualDetails = actual.deepCopy();
        ObjectNode expectedDetails = expected.deepCopy();
        actualDetails.remove("monto");
        expectedDetails.remove("monto");
        assertThat(actualDetails).isEqualTo(expectedDetails);
    }

    private String path(long repair) {
        return "/api/reparaciones/" + repair + "/cobros";
    }
}
