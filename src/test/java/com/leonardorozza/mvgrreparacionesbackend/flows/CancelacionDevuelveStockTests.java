package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Decision D1: cancelling an order returns the stock of its inventory parts, except the ones the client keeps out. */
class CancelacionDevuelveStockTests extends IntegrationTestBase {

    private record Fx(String token, long repairId, long articleA, long articleB, long partA, long partB, long freePart) { }

    /** Article A: stock 10, part of 3. Article B: stock 8, part of 2. Plus a free-text part with no article. */
    private Fx fixture() throws Exception {
        String u = UUID.randomUUID().toString();
        String token = registrar("Taller Dev " + u, "dev-" + u + "@test.com");
        activarPro(token);
        long a = article(token, "Pin", 10);
        long b = article(token, "Flex", 8);
        long repairId = node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "116900", "equipoMarca", "Motorola",
                "equipoModelo", "G60", "descripcionProblema", "no carga")))
                .andExpect(status().isCreated())).at("/reparacion/id").asLong();
        long partA = part(token, repairId, a, 3);
        long partB = part(token, repairId, b, 2);
        long free = idOf(authPost("/api/repuestos", token, json(Map.of(
                "nombre", "Cinta", "precio", 100, "reparacionId", repairId, "cantidad", 4)))
                .andExpect(status().isCreated()));
        return new Fx(token, repairId, a, b, partA, partB, free);
    }

    private long article(String token, String name, int stock) throws Exception {
        return idOf(authPost("/api/inventario", token, json(Map.of(
                "nombre", name, "precio", 1000, "stock", stock, "stockMinimo", 0)))
                .andExpect(status().isCreated()));
    }

    private long part(String token, long repairId, long articleId, int qty) throws Exception {
        return idOf(authPost("/api/repuestos", token, json(Map.of(
                "nombre", "Parte", "precio", 1000, "reparacionId", repairId, "articuloId", articleId,
                "cantidad", qty))).andExpect(status().isCreated()));
    }

    private int stock(Fx f, long articleId) throws Exception {
        return node(authGet("/api/inventario/" + articleId, f.token()).andExpect(status().isOk()))
                .get("stock").asInt();
    }

    private String state(Fx f) throws Exception {
        return node(authGet("/api/reparaciones/" + f.repairId(), f.token()).andExpect(status().isOk()))
                .get("estado").asText();
    }

    private JsonNode part(Fx f, long partId) throws Exception {
        return node(authGet("/api/repuestos/" + partId, f.token()).andExpect(status().isOk()));
    }

    private ResultActions patch(Fx f, Map<String, Object> body) throws Exception {
        return authPatch("/api/reparaciones/" + f.repairId() + "/estado", f.token(), json(body));
    }

    @Test
    void cancellingReturnsAllInventoryStockAndMarksThePartsReturned() throws Exception {
        Fx f = fixture();
        assertThat(stock(f, f.articleA())).isEqualTo(7);
        assertThat(stock(f, f.articleB())).isEqualTo(6);

        patch(f, Map.of("estado", "CANCELADO", "precioFinal", 0)).andExpect(status().isOk());

        assertThat(stock(f, f.articleA())).isEqualTo(10);
        assertThat(stock(f, f.articleB())).isEqualTo(8);
        assertThat(part(f, f.partA()).get("stockDevuelto").asBoolean()).isTrue();
        assertThat(part(f, f.partB()).get("stockDevuelto").asBoolean()).isTrue();
        // Free-text part: nothing to return, and it stays as it was.
        JsonNode free = part(f, f.freePart());
        assertThat(free.get("stockDevuelto").asBoolean()).isFalse();
        assertThat(free.get("articuloId").isNull()).isTrue();
        // The part rows stay on the order as a record.
        assertThat(part(f, f.partA()).get("articuloId").asLong()).isEqualTo(f.articleA());
    }

    @Test
    void namedPartsStayConsumedAndTheRestIsReturned() throws Exception {
        Fx f = fixture();

        patch(f, Map.of("estado", "CANCELADO", "precioFinal", 0,
                "repuestosSinDevolver", List.of(f.partA()))).andExpect(status().isOk());

        assertThat(stock(f, f.articleA())).isEqualTo(7);
        assertThat(stock(f, f.articleB())).isEqualTo(8);
        assertThat(part(f, f.partA()).get("stockDevuelto").asBoolean()).isFalse();
        assertThat(part(f, f.partB()).get("stockDevuelto").asBoolean()).isTrue();
    }

    @Test
    void anIdThatIsNotAnInventoryPartOfThisOrderIsRejectedAndNothingChanges() throws Exception {
        Fx f = fixture();
        Fx other = fixture();

        for (long bad : new long[] {f.freePart(), other.partA(), 999999L}) {
            JsonNode body = node(patch(f, Map.of("estado", "CANCELADO", "precioFinal", 0,
                    "repuestosSinDevolver", List.of(f.partA(), bad))).andExpect(status().isBadRequest()));
            assertThat(body.get("code").asText()).isEqualTo("REPUESTO_SIN_DEVOLVER_INVALIDO");
            assertThat(body.get("message").asText()).contains("repuestos de esta reparación");
        }

        assertThat(state(f)).isEqualTo("INGRESADO");
        assertThat(stock(f, f.articleA())).isEqualTo(7);
        assertThat(stock(f, f.articleB())).isEqualTo(6);
        assertThat(part(f, f.partA()).get("stockDevuelto").asBoolean()).isFalse();
        assertThat(stock(other, other.articleA())).isEqualTo(7);
    }

    @Test
    void namedPartsWithAnotherTargetStateAreRejected() throws Exception {
        Fx f = fixture();

        JsonNode body = node(patch(f, Map.of("estado", "EN_DIAGNOSTICO",
                "repuestosSinDevolver", List.of(f.partA()))).andExpect(status().isBadRequest()));

        assertThat(body.get("code").asText()).isEqualTo("REPUESTO_SIN_DEVOLVER_INVALIDO");
        assertThat(body.get("message").asText()).startsWith("Solo al cancelar la reparación");
        assertThat(state(f)).isEqualTo("INGRESADO");
        // An empty list is the same as not sending it.
        patch(f, Map.of("estado", "EN_DIAGNOSTICO", "repuestosSinDevolver", List.of())).andExpect(status().isOk());
    }

    @Test
    void aFailedCancelDoesNotReturnStock() throws Exception {
        Fx f = fixture();

        JsonNode body = node(patch(f, Map.of("estado", "CANCELADO")).andExpect(status().isConflict()));

        assertThat(body.get("code").asText()).isEqualTo("PRECIO_FINAL_REQUERIDO");
        assertThat(state(f)).isEqualTo("INGRESADO");
        assertThat(stock(f, f.articleA())).isEqualTo(7);
        assertThat(part(f, f.partA()).get("stockDevuelto").asBoolean()).isFalse();
    }

    @Test
    void cancellingThroughTheFullEditAlsoReturnsEverything() throws Exception {
        Fx f = fixture();
        JsonNode actual = node(authGet("/api/reparaciones/" + f.repairId(), f.token()).andExpect(status().isOk()));
        Map<String, Object> body = new HashMap<>();
        body.put("equipoId", actual.get("equipoId").asLong());
        body.put("descripcionProblema", actual.get("descripcionProblema").asText());
        body.put("estado", "CANCELADO");
        body.put("precioFinal", 0);

        authPut("/api/reparaciones/" + f.repairId(), f.token(), json(body)).andExpect(status().isOk());

        assertThat(stock(f, f.articleA())).isEqualTo(10);
        assertThat(stock(f, f.articleB())).isEqualTo(8);
        assertThat(part(f, f.partA()).get("stockDevuelto").asBoolean()).isTrue();
    }

    @Test
    void abandoningKeepsTheStockConsumed() throws Exception {
        Fx f = fixture();
        patch(f, Map.of("estado", "EN_PROCESO")).andExpect(status().isOk());
        patch(f, Map.of("estado", "COMPLETADO")).andExpect(status().isOk());

        patch(f, Map.of("estado", "ABANDONADO", "precioFinal", 0)).andExpect(status().isOk());

        assertThat(stock(f, f.articleA())).isEqualTo(7);
        assertThat(stock(f, f.articleB())).isEqualTo(6);
        assertThat(part(f, f.partA()).get("stockDevuelto").asBoolean()).isFalse();
    }

    @Test
    void aNullElementInTheKeepOutListIsA400AndNothingChanges() throws Exception {
        Fx f = fixture();

        for (List<Long> lista : List.of(java.util.Collections.singletonList((Long) null),
                java.util.Arrays.asList(f.partA(), null))) {
            Map<String, Object> body = new HashMap<>();
            body.put("estado", "CANCELADO");
            body.put("precioFinal", 0);
            body.put("repuestosSinDevolver", lista);
            patch(f, body).andExpect(status().isBadRequest());
        }

        assertThat(state(f)).isEqualTo("INGRESADO");
        assertThat(stock(f, f.articleA())).isEqualTo(7);
        assertThat(stock(f, f.articleB())).isEqualTo(6);
        assertThat(part(f, f.partA()).get("stockDevuelto").asBoolean()).isFalse();
        assertThat(part(f, f.partB()).get("stockDevuelto").asBoolean()).isFalse();
    }

    /**
     * In {@code actualizar} nothing that can fail runs after the stock return (the later steps only set fields and
     * save), and the whole method is one transaction. So this covers the closest failing PUT cancel: the explicit
     * final price is missing (409), which is checked before the return. Stock and flags must stay as they were.
     */
    @Test
    void aFailedFullEditCancelDoesNotReturnStock() throws Exception {
        Fx f = fixture();
        JsonNode actual = node(authGet("/api/reparaciones/" + f.repairId(), f.token()).andExpect(status().isOk()));
        Map<String, Object> body = new HashMap<>();
        body.put("equipoId", actual.get("equipoId").asLong());
        body.put("descripcionProblema", actual.get("descripcionProblema").asText());
        body.put("estado", "CANCELADO");

        JsonNode error = node(authPut("/api/reparaciones/" + f.repairId(), f.token(), json(body))
                .andExpect(status().isConflict()));

        assertThat(error.get("code").asText()).isEqualTo("PRECIO_FINAL_REQUERIDO");
        assertThat(state(f)).isEqualTo("INGRESADO");
        assertThat(stock(f, f.articleA())).isEqualTo(7);
        assertThat(stock(f, f.articleB())).isEqualTo(6);
        assertThat(part(f, f.partA()).get("stockDevuelto").asBoolean()).isFalse();
        assertThat(part(f, f.partB()).get("stockDevuelto").asBoolean()).isFalse();
    }

    /** Review R3-returned-part-delete-unguarded: a returned part can never give its stock back a second time. */
    @Test
    void aReturnedPartCannotBeDeletedOrEditedSoItsStockIsNeverReturnedTwice() throws Exception {
        Fx f = fixture();
        patch(f, Map.of("estado", "CANCELADO", "precioFinal", 0)).andExpect(status().isOk());
        assertThat(stock(f, f.articleA())).isEqualTo(10);

        authDelete("/api/repuestos/" + f.partA(), f.token()).andExpect(status().isConflict());
        authPut("/api/repuestos/" + f.partA(), f.token(), json(Map.of(
                "nombre", "Parte", "precio", 1000, "reparacionId", f.repairId(), "articuloId", f.articleA(),
                "cantidad", 1))).andExpect(status().isConflict());

        assertThat(stock(f, f.articleA())).isEqualTo(10);
        assertThat(part(f, f.partA()).get("stockDevuelto").asBoolean()).isTrue();
    }
}
