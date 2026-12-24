package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Counter sales: stock, money and the sale itself move together, and nothing is ever deleted. */
class VentasTests extends IntegrationTestBase {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private BusinessCalendar calendar;

    private String taller() throws Exception {
        String u = UUID.randomUUID().toString();
        String token = registrar("Taller Venta " + u, "venta-" + u + "@test.com");
        activarPro(token);
        return token;
    }

    private String empleado(String admin, String nombre) throws Exception {
        String email = "vende-" + UUID.randomUUID() + "@test.com";
        authPost("/api/usuarios", admin, json(Map.of("username", nombre, "email", email, "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail(email);
        return login(email, "secret123");
    }

    private long articulo(String token, String nombre, int precio, Integer costo, int stock) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("nombre", nombre, "precio", precio, "stock", stock));
        if (costo != null) body.put("costo", costo);
        return idOf(authPost("/api/inventario", token, json(body)).andExpect(status().isCreated()));
    }

    private static Map<String, Object> delInventario(long articulo, int cantidad, int precio) {
        return Map.of("articuloId", articulo, "cantidad", cantidad, "precio", precio);
    }

    private static Map<String, Object> suelto(String nombre, int cantidad, int precio) {
        return Map.of("nombre", nombre, "cantidad", cantidad, "precio", precio);
    }

    @SafeVarargs
    private ResultActions vender(String token, UUID operacion, String metodo, Map<String, Object>... items) throws Exception {
        return authPost("/api/ventas", token, json(Map.of("operacionId", operacion, "metodo", metodo, "items", List.of(items))));
    }

    @SafeVarargs
    private JsonNode venta(String token, Map<String, Object>... items) throws Exception {
        return node(vender(token, UUID.randomUUID(), "EFECTIVO", items).andExpect(status().isCreated()));
    }

    private int stock(String token, long articulo) throws Exception {
        return node(authGet("/api/inventario/" + articulo, token).andExpect(status().isOk())).get("stock").asInt();
    }

    private JsonNode movimientos(String token, long articulo) throws Exception {
        return node(authGet("/api/inventario/" + articulo + "/movimientos", token).andExpect(status().isOk())).get("content");
    }

    private JsonNode caja(String token) throws Exception {
        return node(authGet("/api/caja", token).andExpect(status().isOk()));
    }

    private static String codigo(JsonNode error) {
        return error.get("code").asText();
    }

    private long ventasDe(String token) throws Exception {
        return jdbc.queryForObject("SELECT COUNT(*) FROM ventas WHERE taller_id = ?", Long.class, tallerIdFromToken(token));
    }

    @Test
    void sellingFromTheInventoryTakesTheStockAndTheMoneyTogether() throws Exception {
        String t = taller();
        long funda = articulo(t, "Funda iPhone 13", 8000, 3000, 10);

        JsonNode venta = venta(t, delInventario(funda, 2, 8000), suelto("Vidrio templado", 1, 5000));

        assertThat(venta.get("numero").asInt()).isEqualTo(1);
        assertThat(venta.get("total").decimalValue()).isEqualByComparingTo("21000");
        assertThat(venta.get("metodo").asText()).isEqualTo("EFECTIVO");
        assertThat(venta.get("vendedor").asText()).isEqualTo("Admin");
        assertThat(venta.get("estado").asText()).isEqualTo("ACTIVA");
        assertThat(venta.get("fecha").asText()).isNotBlank();
        assertThat(venta.get("items")).hasSize(2);
        JsonNode primera = venta.get("items").get(0);
        assertThat(primera.get("nombre").asText()).isEqualTo("Funda iPhone 13");
        assertThat(primera.get("cantidad").asInt()).isEqualTo(2);
        assertThat(primera.get("subtotal").decimalValue()).isEqualByComparingTo("16000");
        assertThat(primera.get("costo").decimalValue()).isEqualByComparingTo("3000");
        assertThat(venta.get("items").get(1).get("articuloId").isNull()).isTrue();
        assertThat(venta.get("items").get(1).get("costo").isNull()).isTrue();

        assertThat(stock(t, funda)).isEqualTo(8);
        JsonNode movimiento = movimientos(t, funda).get(0);
        assertThat(movimiento.get("tipo").asText()).isEqualTo("VENTA");
        assertThat(movimiento.get("delta").asInt()).isEqualTo(-2);
        assertThat(movimiento.get("motivo").asText()).isEqualTo("Venta N.º 1");
        assertThat(movimiento.get("usuario").asText()).isEqualTo("Admin");

        JsonNode caja = caja(t);
        assertThat(caja.get("totalCobrado").decimalValue()).isEqualByComparingTo("21000");
        JsonNode cobro = caja.get("cobros").get(0);
        assertThat(cobro.get("reparacionId").isNull()).isTrue();
        assertThat(cobro.get("ventaId").asLong()).isEqualTo(venta.get("id").asLong());
        assertThat(cobro.get("ventaNumero").asInt()).isEqualTo(1);
        assertThat(cobro.get("registradoPorNombre").asText()).isEqualTo("Admin");
    }

    @Test
    void aRepairChargeRemembersWhoRegisteredIt() throws Exception {
        String t = taller();
        long orden = node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "1177001", "equipoMarca", "Motorola", "equipoModelo", "G60",
                "descripcionProblema", "no carga", "precioEstimado", 9000))).andExpect(status().isCreated()))
                .at("/reparacion/id").asLong();
        JsonNode cobro = node(authPost("/api/reparaciones/" + orden + "/cobros", t,
                json(Map.of("monto", 9000, "metodo", "EFECTIVO"))).andExpect(status().isCreated()));
        assertThat(cobro.get("registradoPorNombre").asText()).isEqualTo("Admin");
        assertThat(cobro.get("reparacionId").asLong()).isEqualTo(orden);
        assertThat(cobro.get("ventaId").isNull()).isTrue();
    }

    @Test
    void numbersAreConsecutivePerWorkshop() throws Exception {
        String a = taller();
        String b = taller();
        assertThat(venta(a, suelto("Cable", 1, 100)).get("numero").asInt()).isEqualTo(1);
        assertThat(venta(a, suelto("Cable", 1, 100)).get("numero").asInt()).isEqualTo(2);
        assertThat(venta(b, suelto("Cable", 1, 100)).get("numero").asInt()).isEqualTo(1);
    }

    @Test
    void aRetryReturnsTheSameSaleAndADifferentTicketWithTheSameIdentityIsRefused() throws Exception {
        String t = taller();
        long cable = articulo(t, "Cable", 1000, null, 5);
        UUID operacion = UUID.randomUUID();
        JsonNode primera = node(vender(t, operacion, "EFECTIVO", delInventario(cable, 1, 1000)).andExpect(status().isCreated()));
        JsonNode repetida = node(vender(t, operacion, "EFECTIVO", delInventario(cable, 1, 1000)).andExpect(status().isCreated()));

        assertThat(repetida.get("id").asLong()).isEqualTo(primera.get("id").asLong());
        assertThat(stock(t, cable)).isEqualTo(4);
        assertThat(caja(t).get("cantidad").asInt()).isEqualTo(1);
        assertThat(codigo(node(vender(t, operacion, "EFECTIVO", delInventario(cable, 2, 1000))
                .andExpect(status().isConflict())))).isEqualTo("VENTA_OPERACION_CONFLICTO");
        assertThat(codigo(node(vender(t, operacion, "TARJETA", delInventario(cable, 1, 1000))
                .andExpect(status().isConflict())))).isEqualTo("VENTA_OPERACION_CONFLICTO");
        assertThat(stock(t, cable)).isEqualTo(4);
    }

    @Test
    void sellingMoreThanThereIsLeavesNothingBehind() throws Exception {
        String t = taller();
        long cable = articulo(t, "Cable", 1000, null, 5);
        long funda = articulo(t, "Funda", 1000, null, 1);

        JsonNode error = node(vender(t, UUID.randomUUID(), "EFECTIVO", delInventario(cable, 1, 1000), delInventario(funda, 2, 1000))
                .andExpect(status().isBadRequest()));

        assertThat(codigo(error)).isEqualTo("STOCK_INSUFICIENTE");
        assertThat(error.at("/details/articuloId").asLong()).isEqualTo(funda);
        assertThat(error.at("/details/stock").asInt()).isEqualTo(1);
        assertThat(stock(t, cable)).isEqualTo(5);
        assertThat(ventasDe(t)).isZero();
        assertThat(caja(t).get("cantidad").asInt()).isZero();

        // The same article on two lines is counted together.
        assertThat(codigo(node(vender(t, UUID.randomUUID(), "EFECTIVO", delInventario(cable, 3, 1000), delInventario(cable, 3, 900))
                .andExpect(status().isBadRequest())))).isEqualTo("STOCK_INSUFICIENTE");
        assertThat(stock(t, cable)).isEqualTo(5);
    }

    @Test
    void invalidTicketsAreRefused() throws Exception {
        String t = taller();
        long cable = articulo(t, "Cable", 1000, null, 5);
        UUID op = UUID.randomUUID();
        authPost("/api/ventas", t, json(Map.of("operacionId", op, "metodo", "EFECTIVO", "items", List.of()))).andExpect(status().isBadRequest());
        authPost("/api/ventas", t, json(Map.of("operacionId", op, "items", List.of(suelto("A", 1, 10))))).andExpect(status().isBadRequest());
        authPost("/api/ventas", t, json(Map.of("metodo", "EFECTIVO", "items", List.of(suelto("A", 1, 10))))).andExpect(status().isBadRequest());
        vender(t, op, "EFECTIVO", suelto("  ", 1, 10)).andExpect(status().isBadRequest());
        vender(t, op, "EFECTIVO", Map.of("cantidad", 1, "precio", 10)).andExpect(status().isBadRequest());
        vender(t, op, "EFECTIVO", suelto("A", 0, 10)).andExpect(status().isBadRequest());
        vender(t, op, "EFECTIVO", suelto("A", 1, 0)).andExpect(status().isBadRequest());
        assertThat(codigo(node(vender(t, op, "EFECTIVO", suelto("A", 900, 99999999)).andExpect(status().isBadRequest()))))
                .isEqualTo("TOTAL_DEMASIADO_ALTO");
        authPost("/api/inventario/" + cable + "/archivo", t).andExpect(status().isOk());
        assertThat(codigo(node(vender(t, op, "EFECTIVO", delInventario(cable, 1, 1000)).andExpect(status().isConflict()))))
                .isEqualTo("ARTICULO_ARCHIVADO");
        assertThat(ventasDe(t)).isZero();
    }

    @Test
    void voidingReturnsTheStockAndTakesTheMoneyOut() throws Exception {
        String t = taller();
        long cable = articulo(t, "Cable", 1000, null, 5);
        long id = venta(t, delInventario(cable, 2, 1000)).get("id").asLong();

        JsonNode anulada = node(authPost("/api/ventas/" + id + "/anulacion", t, json(Map.of("motivo", " Se arrepintió ")))
                .andExpect(status().isOk()));

        assertThat(anulada.get("estado").asText()).isEqualTo("ANULADA");
        assertThat(anulada.get("anuladaPor").asText()).isEqualTo("Admin");
        assertThat(anulada.get("motivoAnulacion").asText()).isEqualTo("Se arrepintió");
        assertThat(anulada.get("stockDevuelto").asBoolean()).isTrue();
        assertThat(anulada.get("puedeAnular").asBoolean()).isFalse();
        assertThat(stock(t, cable)).isEqualTo(5);
        assertThat(movimientos(t, cable).get(0).get("tipo").asText()).isEqualTo("VENTA_ANULADA");
        assertThat(movimientos(t, cable).get(0).get("motivo").asText()).isEqualTo("Venta N.º 1 anulada: Se arrepintió");
        assertThat(caja(t).get("totalCobrado").decimalValue()).isEqualByComparingTo("0");
        assertThat(codigo(node(authPost("/api/ventas/" + id + "/anulacion", t, json(Map.of("motivo", "otra vez")))
                .andExpect(status().isConflict())))).isEqualTo("VENTA_YA_ANULADA");
        assertThat(stock(t, cable)).isEqualTo(5);
        // The number is not reused and the sale stays.
        assertThat(venta(t, suelto("Otro", 1, 10)).get("numero").asInt()).isEqualTo(2);
        authGet("/api/ventas/" + id, t).andExpect(status().isOk());
    }

    @Test
    void whatDidNotComeBackStaysOutOfTheStock() throws Exception {
        String t = taller();
        long cable = articulo(t, "Cable", 1000, null, 5);
        long id = venta(t, delInventario(cable, 2, 1000)).get("id").asLong();
        JsonNode anulada = node(authPost("/api/ventas/" + id + "/anulacion", t, json(Map.of("motivo", "Vino roto", "devolverStock", false)))
                .andExpect(status().isOk()));
        assertThat(anulada.get("stockDevuelto").asBoolean()).isFalse();
        assertThat(stock(t, cable)).isEqualTo(3);
        authPost("/api/ventas/" + id + "/anulacion", t, json(Map.of("motivo", " "))).andExpect(status().isBadRequest());
    }

    @Test
    void anEmployeeSellsSeesOnlyTheirOwnDayAndNeverTheCost() throws Exception {
        String admin = taller();
        long cable = articulo(admin, "Cable", 1000, 400, 9);
        String ana = empleado(admin, "Ana");
        long deAdmin = venta(admin, delInventario(cable, 1, 1000)).get("id").asLong();
        JsonNode deAna = venta(ana, delInventario(cable, 1, 1000));

        assertThat(deAna.get("vendedor").asText()).isEqualTo("Ana");
        assertThat(deAna.get("items").get(0).get("costo").isNull()).isTrue();
        JsonNode lista = node(authGet("/api/ventas", ana).andExpect(status().isOk())).get("content");
        assertThat(lista).hasSize(1);
        assertThat(lista.get(0).get("id").asLong()).isEqualTo(deAna.get("id").asLong());
        authGet("/api/ventas/" + deAdmin, ana).andExpect(status().isNotFound());
        authPost("/api/ventas/" + deAdmin + "/anulacion", ana, json(Map.of("motivo", "x"))).andExpect(status().isNotFound());
        assertThat(codigo(node(authGet("/api/ventas?desde=" + calendar.hoy().minusDays(1), ana).andExpect(status().isForbidden()))))
                .isEqualTo("VENTAS_SOLO_DEL_DIA");

        JsonNode todas = node(authGet("/api/ventas", admin).andExpect(status().isOk())).get("content");
        assertThat(todas).hasSize(2);
        assertThat(todas.get(0).get("vendedor").asText()).isEqualTo("Ana"); // newest first
        assertThat(node(authGet("/api/ventas/" + deAna.get("id").asLong(), admin)).at("/items/0/costo").decimalValue())
                .isEqualByComparingTo("400");
    }

    @Test
    void theSellerUndoesTheirOwnSaleOnlyRightAfter() throws Exception {
        String admin = taller();
        String ana = empleado(admin, "Ana");
        JsonNode reciente = venta(ana, suelto("Cable", 1, 1000));
        assertThat(reciente.get("puedeAnular").asBoolean()).isTrue();
        authPost("/api/ventas/" + reciente.get("id").asLong() + "/anulacion", ana, json(Map.of("motivo", "Me equivoqué")))
                .andExpect(status().isOk());

        long vieja = venta(ana, suelto("Cable", 1, 1000)).get("id").asLong();
        // A few minutes past midnight the sale would belong to yesterday and be a 404 for the employee.
        LocalDateTime antes = LocalDateTime.now().minusMinutes(11);
        jdbc.update("UPDATE ventas SET created_at = ? WHERE id = ?", antes, vieja);
        if (antes.toLocalDate().equals(calendar.hoy())) {
            assertThat(codigo(node(authPost("/api/ventas/" + vieja + "/anulacion", ana, json(Map.of("motivo", "tarde")))
                    .andExpect(status().isForbidden())))).isEqualTo("VENTA_ANULAR_SOLO_ADMIN");
        }
        authPost("/api/ventas/" + vieja + "/anulacion", admin, json(Map.of("motivo", "La anula el dueño"))).andExpect(status().isOk());
    }

    @Test
    void anotherWorkshopNeitherSeesNorSellsWhatIsNotTheirs() throws Exception {
        String a = taller();
        String b = taller();
        long cable = articulo(a, "Cable", 1000, null, 5);
        long id = venta(a, delInventario(cable, 1, 1000)).get("id").asLong();
        authGet("/api/ventas/" + id, b).andExpect(status().isNotFound());
        authPost("/api/ventas/" + id + "/anulacion", b, json(Map.of("motivo", "x"))).andExpect(status().isNotFound());
        vender(b, UUID.randomUUID(), "EFECTIVO", delInventario(cable, 1, 1000)).andExpect(status().isNotFound());
        assertThat(node(authGet("/api/ventas", b)).get("content")).isEmpty();
        assertThat(stock(a, cable)).isEqualTo(4);
    }

    @Test
    void sellingAndVoidingNeedProButThePastStaysReadable() throws Exception {
        String t = taller();
        long id = venta(t, suelto("Cable", 1, 1000)).get("id").asLong();
        configurarSuscripcion(t, PlanType.FREE, EstadoSuscripcion.ACTIVA);
        vender(t, UUID.randomUUID(), "EFECTIVO", suelto("Cable", 1, 1000)).andExpect(status().isPaymentRequired());
        authPost("/api/ventas/" + id + "/anulacion", t, json(Map.of("motivo", "x"))).andExpect(status().isPaymentRequired());
        assertThat(node(authGet("/api/ventas", t).andExpect(status().isOk())).get("content")).hasSize(1);
    }

    @Test
    void aSoldArticleIsArchivedNotDeleted() throws Exception {
        String t = taller();
        long cable = articulo(t, "Cable", 1000, null, 5);
        venta(t, delInventario(cable, 1, 1000));
        assertThat(node(authGet("/api/inventario/" + cable, t)).get("enUso").asBoolean()).isTrue();
        assertThat(node(authGet("/api/inventario", t)).at("/content/0/enUso").asBoolean()).isTrue();
        assertThat(codigo(node(authDelete("/api/inventario/" + cable, t).andExpect(status().isConflict())))).isEqualTo("ARTICULO_EN_USO");
    }

    @Test
    void aLaterPriceOrNameChangeDoesNotRewriteTheSale() throws Exception {
        String t = taller();
        long cable = articulo(t, "Cable", 1000, 400, 5);
        long id = venta(t, delInventario(cable, 1, 900)).get("id").asLong(); // charged less than the list price
        authPut("/api/inventario/" + cable, t, json(Map.of("nombre", "Cable USB-C", "precio", 2000, "costo", 900))).andExpect(status().isOk());
        JsonNode item = node(authGet("/api/ventas/" + id, t)).at("/items/0");
        assertThat(item.get("nombre").asText()).isEqualTo("Cable");
        assertThat(item.get("precio").decimalValue()).isEqualByComparingTo("900");
        assertThat(item.get("costo").decimalValue()).isEqualByComparingTo("400");
    }

    @Test
    void theDashboardAndTheReportCountSalesAsMoneyTaken() throws Exception {
        String t = taller();
        long id = venta(t, suelto("Cable", 2, 1500)).get("id").asLong();
        assertThat(node(authGet("/api/dashboard", t).andExpect(status().isOk())).findValue("cobradoHoy").decimalValue())
                .isEqualByComparingTo("3000");

        authPost("/api/ventas/" + id + "/anulacion", t, json(Map.of("motivo", "x"))).andExpect(status().isOk());
        assertThat(node(authGet("/api/dashboard", t)).findValue("cobradoHoy").decimalValue()).isEqualByComparingTo("0");
    }

    @Test
    void profitShowsSalesApartFromRepairs() throws Exception {
        String t = taller();
        long cable = articulo(t, "Cable", 1000, 400, 20);
        long funda = articulo(t, "Funda", 5000, null, 20);
        venta(t, delInventario(cable, 3, 1000), delInventario(funda, 1, 5000), suelto("Vidrio", 2, 700));
        venta(t, delInventario(cable, 1, 900));
        long anulada = venta(t, delInventario(cable, 5, 1000)).get("id").asLong();
        authPost("/api/ventas/" + anulada + "/anulacion", t, json(Map.of("motivo", "x"))).andExpect(status().isOk());

        JsonNode mes = node(authGet("/api/ganancias", t).andExpect(status().isOk()));

        assertThat(mes.get("reparaciones").asInt()).isZero();
        assertThat(mes.get("total").decimalValue()).isEqualByComparingTo("0");
        JsonNode ventas = mes.get("ventas");
        assertThat(ventas.get("cantidad").asInt()).isEqualTo(2);
        assertThat(ventas.get("total").decimalValue()).isEqualByComparingTo("10300");
        assertThat(ventas.get("costo").decimalValue()).isEqualByComparingTo("1600");
        assertThat(ventas.get("ganancia").decimalValue()).isEqualByComparingTo("2300"); // only what has a cost
        assertThat(ventas.get("sinCosto").asInt()).isEqualTo(2); // products without cost: the case and the glass
    }

    @Test
    void profitOfSalesIsUnknownWhenNothingHasACost() throws Exception {
        String t = taller();
        assertThat(node(authGet("/api/ganancias", t)).at("/ventas/cantidad").asInt()).isZero();
        assertThat(node(authGet("/api/ganancias", t)).at("/ventas/ganancia").isNull()).isTrue();
        venta(t, suelto("Vidrio", 1, 700));
        JsonNode ventas = node(authGet("/api/ganancias?desde=" + calendar.hoy() + "&hasta=" + calendar.hoy(), t)
                .andExpect(status().isOk())).get("ventas");
        assertThat(ventas.get("total").decimalValue()).isEqualByComparingTo("700");
        assertThat(ventas.get("ganancia").isNull()).isTrue();
    }
}
