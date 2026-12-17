package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Decision D2: every stock change of an article leaves a movement row, listed newest first. */
class HistorialMovimientosStockTests extends IntegrationTestBase {

    private String taller() throws Exception {
        String u = UUID.randomUUID().toString();
        String token = registrar("Taller Hist " + u, "hist-" + u + "@test.com");
        activarPro(token);
        return token;
    }

    private long article(String token, String name, int stock) throws Exception {
        return idOf(authPost("/api/inventario", token, json(Map.of(
                "nombre", name, "precio", 1000, "stock", stock, "stockMinimo", 0)))
                .andExpect(status().isCreated()));
    }

    private long order(String token, String phone) throws Exception {
        return node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", phone, "equipoMarca", "Motorola",
                "equipoModelo", "G60", "descripcionProblema", "no carga")))
                .andExpect(status().isCreated())).at("/reparacion/id").asLong();
    }

    private String orderNumber(String token, long repairId) throws Exception {
        return node(authGet("/api/reparaciones/" + repairId, token).andExpect(status().isOk()))
                .get("numeroOrden").asText();
    }

    private long part(String token, long repairId, long articleId, int qty) throws Exception {
        return idOf(authPost("/api/repuestos", token, json(Map.of(
                "nombre", "Parte", "precio", 1000, "reparacionId", repairId, "articuloId", articleId,
                "cantidad", qty))).andExpect(status().isCreated()));
    }

    private void putPart(String token, long partId, long repairId, Long articleId, int qty) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("nombre", "Parte");
        body.put("precio", 1000);
        body.put("reparacionId", repairId);
        body.put("articuloId", articleId);
        body.put("cantidad", qty);
        authPut("/api/repuestos/" + partId, token, json(body)).andExpect(status().isOk());
    }

    private int stock(String token, long articleId) throws Exception {
        return node(authGet("/api/inventario/" + articleId, token).andExpect(status().isOk()))
                .get("stock").asInt();
    }

    private JsonNode history(String token, long articleId) throws Exception {
        return node(authGet("/api/inventario/" + articleId + "/movimientos", token)
                .andExpect(status().isOk())).get("content");
    }

    @Test
    void creatingAnArticleWithStockRecordsTheInitialMovement() throws Exception {
        String t = taller();
        long a = article(t, "Pin", 10);
        long empty = article(t, "Flex", 0);

        JsonNode rows = history(t, a);
        assertThat(rows).hasSize(1);
        JsonNode m = rows.get(0);
        assertThat(m.get("tipo").asText()).isEqualTo("STOCK_INICIAL");
        assertThat(m.get("delta").asInt()).isEqualTo(10);
        assertThat(m.get("stockResultante").asInt()).isEqualTo(10);
        assertThat(m.get("usuario").asText()).isEqualTo("Admin");
        assertThat(m.get("fecha").asText()).isNotBlank();
        assertThat(m.get("reparacionId").isNull()).isTrue();
        assertThat(history(t, empty)).isEmpty();
    }

    @Test
    void anAdjustmentRecordsDeltaMotivoUserAndResultingStock() throws Exception {
        String t = taller();
        long a = article(t, "Pin", 10);

        authPost("/api/inventario/" + a + "/ajuste", t, json(Map.of("delta", -3, "motivo", "Se rompieron")))
                .andExpect(status().isOk());
        authPost("/api/inventario/" + a + "/ajuste", t, json(Map.of("delta", 5))).andExpect(status().isOk());

        JsonNode rows = history(t, a);
        assertThat(rows).hasSize(3);
        // Newest first.
        assertThat(rows.get(0).get("tipo").asText()).isEqualTo("AJUSTE");
        assertThat(rows.get(0).get("delta").asInt()).isEqualTo(5);
        assertThat(rows.get(0).get("stockResultante").asInt()).isEqualTo(12);
        assertThat(rows.get(0).get("motivo").isNull()).isTrue();
        assertThat(rows.get(1).get("delta").asInt()).isEqualTo(-3);
        assertThat(rows.get(1).get("stockResultante").asInt()).isEqualTo(7);
        assertThat(rows.get(1).get("motivo").asText()).isEqualTo("Se rompieron");
        assertThat(rows.get(1).get("usuario").asText()).isEqualTo("Admin");
        assertThat(rows.get(2).get("tipo").asText()).isEqualTo("STOCK_INICIAL");
    }

    @Test
    void partCreateQuantityChangeAndDeleteAreRecordedWithTheOrder() throws Exception {
        String t = taller();
        long a = article(t, "Pin", 10);
        long repair = order(t, "116910");
        String number = orderNumber(t, repair);

        long p = part(t, repair, a, 3);
        putPart(t, p, repair, a, 5);
        authDelete("/api/repuestos/" + p, t).andExpect(status().isNoContent());

        JsonNode rows = history(t, a);
        assertThat(rows).hasSize(4);
        assertThat(rows.get(0).get("tipo").asText()).isEqualTo("REPUESTO_QUITADO");
        assertThat(rows.get(0).get("delta").asInt()).isEqualTo(5);
        assertThat(rows.get(0).get("stockResultante").asInt()).isEqualTo(10);
        assertThat(rows.get(1).get("tipo").asText()).isEqualTo("REPUESTO_MODIFICADO");
        assertThat(rows.get(1).get("delta").asInt()).isEqualTo(-2);
        assertThat(rows.get(1).get("stockResultante").asInt()).isEqualTo(5);
        assertThat(rows.get(2).get("tipo").asText()).isEqualTo("REPUESTO_AGREGADO");
        assertThat(rows.get(2).get("delta").asInt()).isEqualTo(-3);
        assertThat(rows.get(2).get("stockResultante").asInt()).isEqualTo(7);
        assertThat(rows.get(2).get("reparacionId").asLong()).isEqualTo(repair);
        assertThat(rows.get(2).get("numeroOrden").asText()).isEqualTo(number);
        assertThat(rows.get(2).get("usuario").asText()).isEqualTo("Admin");
        assertThat(stock(t, a)).isEqualTo(10);
    }

    @Test
    void relinkingAPartRecordsTwoRowsAndUnlinkingReturnsStockInOne() throws Exception {
        String t = taller();
        long a = article(t, "Pin", 10);
        long b = article(t, "Flex", 10);
        long repair = order(t, "116911");
        long p = part(t, repair, a, 3);

        putPart(t, p, repair, b, 2);

        JsonNode rowsA = history(t, a);
        assertThat(rowsA.get(0).get("tipo").asText()).isEqualTo("REPUESTO_MODIFICADO");
        assertThat(rowsA.get(0).get("delta").asInt()).isEqualTo(3);
        assertThat(rowsA.get(0).get("stockResultante").asInt()).isEqualTo(10);
        JsonNode rowsB = history(t, b);
        assertThat(rowsB).hasSize(2);
        assertThat(rowsB.get(0).get("tipo").asText()).isEqualTo("REPUESTO_MODIFICADO");
        assertThat(rowsB.get(0).get("delta").asInt()).isEqualTo(-2);
        assertThat(rowsB.get(0).get("stockResultante").asInt()).isEqualTo(8);
        assertThat(rowsB.get(0).get("reparacionId").asLong()).isEqualTo(repair);

        putPart(t, p, repair, null, 2);

        JsonNode afterUnlink = history(t, b);
        assertThat(afterUnlink).hasSize(3);
        assertThat(afterUnlink.get(0).get("delta").asInt()).isEqualTo(2);
        assertThat(afterUnlink.get(0).get("stockResultante").asInt()).isEqualTo(10);
        assertThat(history(t, a)).hasSize(3);
        assertThat(stock(t, b)).isEqualTo(10);
    }

    @Test
    void cancellingRecordsOnlyTheReturnedParts() throws Exception {
        String t = taller();
        long a = article(t, "Pin", 10);
        long b = article(t, "Flex", 8);
        long repair = order(t, "116912");
        String number = orderNumber(t, repair);
        long pa = part(t, repair, a, 3);
        part(t, repair, b, 2);

        authPatch("/api/reparaciones/" + repair + "/estado", t, json(Map.of(
                "estado", "CANCELADO", "precioFinal", 0, "repuestosSinDevolver", List.of(pa))))
                .andExpect(status().isOk());

        // Article A kept out: only initial + add.
        assertThat(history(t, a)).hasSize(2);
        JsonNode rowsB = history(t, b);
        assertThat(rowsB).hasSize(3);
        assertThat(rowsB.get(0).get("tipo").asText()).isEqualTo("DEVUELTO_AL_CANCELAR");
        assertThat(rowsB.get(0).get("delta").asInt()).isEqualTo(2);
        assertThat(rowsB.get(0).get("stockResultante").asInt()).isEqualTo(8);
        assertThat(rowsB.get(0).get("numeroOrden").asText()).isEqualTo(number);
        assertThat(rowsB.get(0).get("usuario").asText()).isEqualTo("Admin");
    }

    @Test
    void aFailedOperationLeavesNoMovementRow() throws Exception {
        String t = taller();
        long a = article(t, "Pin", 2);
        long repair = order(t, "116913");

        authPost("/api/repuestos", t, json(Map.of(
                "nombre", "Parte", "precio", 1000, "reparacionId", repair, "articuloId", a, "cantidad", 5)))
                .andExpect(status().isBadRequest());
        authPost("/api/inventario/" + a + "/ajuste", t, json(Map.of("delta", -9))).andExpect(status().isBadRequest());

        JsonNode rows = history(t, a);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("tipo").asText()).isEqualTo("STOCK_INICIAL");
        assertThat(stock(t, a)).isEqualTo(2);
    }

    @Test
    void historyIsPagedNewestFirst() throws Exception {
        String t = taller();
        long a = article(t, "Pin", 1);
        for (int i = 1; i <= 4; i++) {
            authPost("/api/inventario/" + a + "/ajuste", t, json(Map.of("delta", 1, "motivo", "m" + i)))
                    .andExpect(status().isOk());
        }

        JsonNode p0 = node(authGet("/api/inventario/" + a + "/movimientos?page=0&size=2", t)
                .andExpect(status().isOk()));
        assertThat(p0.at("/page/totalElements").asInt()).isEqualTo(5);
        assertThat(p0.get("content")).hasSize(2);
        assertThat(p0.get("content").get(0).get("motivo").asText()).isEqualTo("m4");
        assertThat(p0.get("content").get(1).get("motivo").asText()).isEqualTo("m3");
        JsonNode p2 = node(authGet("/api/inventario/" + a + "/movimientos?page=2&size=2", t)
                .andExpect(status().isOk()));
        assertThat(p2.get("content")).hasSize(1);
        assertThat(p2.get("content").get(0).get("tipo").asText()).isEqualTo("STOCK_INICIAL");
    }

    @Test
    void historyIsTenantScopedAndStaysReadableWithoutThePlan() throws Exception {
        String t = taller();
        String other = taller();
        long a = article(t, "Pin", 3);

        authGet("/api/inventario/" + a + "/movimientos", other).andExpect(status().isNotFound());

        // Read-only on FREE: the history stays readable; writes need the plan.
        configurarSuscripcion(t, PlanType.FREE, EstadoSuscripcion.ACTIVA);
        authGet("/api/inventario/" + a + "/movimientos", t).andExpect(status().isOk());
        authPost("/api/inventario/" + a + "/ajuste", t, json(Map.of("delta", 1, "motivo", "x")))
                .andExpect(status().is(402));
    }

    @Test
    void aFreeWorkshopStillRecordsTheMovementsOfDeletingAPartAndCancelling() throws Exception {
        String t = taller();
        long a = article(t, "Pin", 10);
        long repair = order(t, "116914");
        long p1 = part(t, repair, a, 3);
        long repair2 = order(t, "116915");
        part(t, repair2, a, 2);

        configurarSuscripcion(t, PlanType.FREE, EstadoSuscripcion.ACTIVA);
        authDelete("/api/repuestos/" + p1, t).andExpect(status().isNoContent());
        authPatch("/api/reparaciones/" + repair2 + "/estado", t, json(Map.of(
                "estado", "CANCELADO", "precioFinal", 0))).andExpect(status().isOk());

        activarPro(t);
        JsonNode rows = history(t, a);
        assertThat(rows.get(0).get("tipo").asText()).isEqualTo("DEVUELTO_AL_CANCELAR");
        assertThat(rows.get(1).get("tipo").asText()).isEqualTo("REPUESTO_QUITADO");
        assertThat(rows.get(0).get("stockResultante").asInt()).isEqualTo(10);
        assertThat(stock(t, a)).isEqualTo(10);
    }

    // ---------- review of D2: attribution of a relink across orders, and order-less parts ----------

    @Test
    void movingAPartToAnotherOrderWithTheSameArticleRecordsOneRowBackOnEachOrder() throws Exception {
        String t = taller();
        long a = article(t, "Pin", 10);
        long orderA = order(t, "119001");
        long orderB = order(t, "119002");
        long p = part(t, orderA, a, 2);

        putPart(t, p, orderB, a, 2);

        // Net stock does not change, but the history explains the move: stock back on A, out on B.
        assertThat(stock(t, a)).isEqualTo(8);
        JsonNode rows = history(t, a);
        assertThat(rows).hasSize(4);
        assertThat(rows.get(0).get("tipo").asText()).isEqualTo("REPUESTO_MODIFICADO");
        assertThat(rows.get(0).get("delta").asInt()).isEqualTo(-2);
        assertThat(rows.get(0).get("stockResultante").asInt()).isEqualTo(8);
        assertThat(rows.get(0).get("reparacionId").asLong()).isEqualTo(orderB);
        assertThat(rows.get(0).get("numeroOrden").asText()).isEqualTo(orderNumber(t, orderB));
        assertThat(rows.get(1).get("tipo").asText()).isEqualTo("REPUESTO_MODIFICADO");
        assertThat(rows.get(1).get("delta").asInt()).isEqualTo(2);
        assertThat(rows.get(1).get("stockResultante").asInt()).isEqualTo(10);
        assertThat(rows.get(1).get("reparacionId").asLong()).isEqualTo(orderA);
        assertThat(rows.get(1).get("numeroOrden").asText()).isEqualTo(orderNumber(t, orderA));
    }

    @Test
    void movingAPartToAnotherOrderAndArticleAttributesEachSideToItsOwnOrder() throws Exception {
        String t = taller();
        long a1 = article(t, "Pin", 10);
        long a2 = article(t, "Flex", 10);
        long orderA = order(t, "119003");
        long orderB = order(t, "119004");
        long p = part(t, orderA, a1, 2);

        putPart(t, p, orderB, a2, 3);

        assertThat(stock(t, a1)).isEqualTo(10);
        assertThat(stock(t, a2)).isEqualTo(7);
        JsonNode back = history(t, a1).get(0);
        assertThat(back.get("delta").asInt()).isEqualTo(2);
        assertThat(back.get("reparacionId").asLong()).isEqualTo(orderA);
        JsonNode out = history(t, a2).get(0);
        assertThat(out.get("delta").asInt()).isEqualTo(-3);
        assertThat(out.get("reparacionId").asLong()).isEqualTo(orderB);
        assertThat(out.get("numeroOrden").asText()).isEqualTo(orderNumber(t, orderB));
    }

    @Test
    void movingAPartAndChangingTheQuantityOnTheSameArticleKeepsTheOrdersApart() throws Exception {
        String t = taller();
        long a = article(t, "Pin", 10);
        long orderA = order(t, "119005");
        long orderB = order(t, "119006");
        long p = part(t, orderA, a, 2);

        putPart(t, p, orderB, a, 5);

        assertThat(stock(t, a)).isEqualTo(5);
        JsonNode rows = history(t, a);
        assertThat(rows.get(0).get("delta").asInt()).isEqualTo(-5);
        assertThat(rows.get(0).get("reparacionId").asLong()).isEqualTo(orderB);
        assertThat(rows.get(1).get("delta").asInt()).isEqualTo(2);
        assertThat(rows.get(1).get("reparacionId").asLong()).isEqualTo(orderA);
    }

    @Test
    void editingTheQuantityOfAnOrderlessPartRecordsAModificationWithoutOrder() throws Exception {
        String t = taller();
        long a = article(t, "Pin", 10);
        long p = idOf(authPost("/api/repuestos", t, json(Map.of(
                "nombre", "Parte", "precio", 1000, "articuloId", a, "cantidad", 2)))
                .andExpect(status().isCreated()));
        assertThat(stock(t, a)).isEqualTo(8);

        Map<String, Object> body = new HashMap<>();
        body.put("nombre", "Parte");
        body.put("precio", 1000);
        body.put("articuloId", a);
        body.put("cantidad", 5);
        authPut("/api/repuestos/" + p, t, json(body)).andExpect(status().isOk());

        assertThat(stock(t, a)).isEqualTo(5);
        JsonNode last = history(t, a).get(0);
        assertThat(last.get("tipo").asText()).isEqualTo("REPUESTO_MODIFICADO");
        assertThat(last.get("delta").asInt()).isEqualTo(-3);
        assertThat(last.get("stockResultante").asInt()).isEqualTo(5);
        assertThat(last.get("reparacionId").isNull()).isTrue();
        assertThat(last.get("numeroOrden").isNull()).isTrue();
    }
}
