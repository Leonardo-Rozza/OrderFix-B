package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Counting the cash of the drawer and comparing it with what was registered. */
public class ArqueosTests extends IntegrationTestBase {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private BusinessCalendar calendar;

    protected String taller() throws Exception {
        String u = UUID.randomUUID().toString();
        String token = registrar("Taller Arqueo " + u, "arqueo-" + u + "@test.com");
        activarPro(token);
        return token;
    }

    protected String empleado(String admin, String nombre) throws Exception {
        String email = "cierra-" + UUID.randomUUID() + "@test.com";
        authPost("/api/usuarios", admin, json(Map.of("username", nombre, "email", email, "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail(email);
        return login(email, "secret123");
    }

    protected static Map<String, Object> cuenta(Object contado) {
        Map<String, Object> body = new HashMap<>(Map.of("operacionId", UUID.randomUUID()));
        body.put("contado", contado);
        return body;
    }

    private static Map<String, Object> con(Map<String, Object> datos, String campo, Object valor) {
        Map<String, Object> copia = new HashMap<>(datos);
        copia.put(campo, valor);
        return copia;
    }

    protected JsonNode empezar(String token, Object contado) throws Exception {
        return node(authPost("/api/arqueos/inicio", token, json(cuenta(contado))).andExpect(status().isCreated()));
    }

    protected ResultActions cerrar(String token, Map<String, Object> datos) throws Exception {
        return authPost("/api/arqueos", token, json(datos));
    }

    protected JsonNode cierre(String token, Object contado) throws Exception {
        return node(cerrar(token, cuenta(contado)).andExpect(status().isCreated()));
    }

    protected JsonNode actual(String token) throws Exception {
        return node(authGet("/api/arqueos/actual", token).andExpect(status().isOk()));
    }

    private JsonNode historial(String token) throws Exception {
        return node(authGet("/api/arqueos", token).andExpect(status().isOk())).get("content");
    }

    private ResultActions anular(String token, long id) throws Exception {
        return authPost("/api/arqueos/" + id + "/anulacion", token, json(Map.of("motivo", "Conté mal")));
    }

    protected long venta(String token, Object precio, String metodo) throws Exception {
        return idOf(authPost("/api/ventas", token, json(Map.of("operacionId", UUID.randomUUID(), "metodo", metodo,
                "items", List.of(Map.of("nombre", "Funda", "cantidad", 1, "precio", precio))))).andExpect(status().isCreated()));
    }

    protected void anularVenta(String token, long id) throws Exception {
        authPost("/api/ventas/" + id + "/anulacion", token, json(Map.of("motivo", "Devolución", "devolverStock", false)))
                .andExpect(status().isOk());
    }

    protected long salida(String token, Object monto, String categoria, String metodo, String fecha) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("operacionId", UUID.randomUUID(), "metodo", metodo, "categoria", categoria));
        body.put("monto", monto);
        body.put("fecha", fecha);
        return idOf(authPost("/api/salidas", token, json(body)).andExpect(status().isCreated()));
    }

    private void anularSalida(String token, long id) throws Exception {
        authPost("/api/salidas/" + id + "/anulacion", token, json(Map.of("motivo", "Error"))).andExpect(status().isOk());
    }

    private static String codigo(ResultActions respuesta) throws Exception {
        return new ObjectMapper().readTree(respuesta.andReturn().getResponse().getContentAsString()).path("code").asText();
    }

    protected static void importe(JsonNode nodo, String campo, String esperado) {
        assertThat(nodo.get(campo).decimalValue()).as(campo + " in " + nodo).isEqualByComparingTo(esperado);
    }

    /** Moves everything the workshop has so far to the past, as if days had gone by. */
    private void pasan(String token, int dias) throws Exception {
        Long taller = tallerIdFromToken(token);
        for (String columna : List.of("arqueos.desde", "arqueos.hasta", "cobros.created_at", "salidas.created_at", "ventas.created_at")) {
            String[] partes = columna.split("\\.");
            jdbc.queryForList("SELECT id, " + partes[1] + " AS t FROM " + partes[0] + " WHERE taller_id = ? AND " + partes[1] + " IS NOT NULL", taller)
                    .forEach(fila -> jdbc.update("UPDATE " + partes[0] + " SET " + partes[1] + " = ? WHERE id = ?",
                            ((java.sql.Timestamp) fila.get("t")).toLocalDateTime().minusDays(dias), fila.get("id")));
        }
    }

    @Test
    void nothingHappensUntilTheOwnerStartsIt() throws Exception {
        String t = taller();
        venta(t, 5000, "EFECTIVO");
        JsonNode antes = actual(t);
        assertThat(antes.get("iniciado").asBoolean()).isFalse();
        assertThat(antes.get("esperado").isNull()).isTrue();
        assertThat(codigo(cerrar(t, cuenta(100)).andExpect(status().isConflict()))).isEqualTo("ARQUEO_SIN_INICIAR");
        String ana = empleado(t, "Ana");
        assertThat(codigo(authPost("/api/arqueos/inicio", ana, json(cuenta(1))).andExpect(status().isForbidden())))
                .isEqualTo("ARQUEO_INICIO_SOLO_ADMIN");

        JsonNode inicio = empezar(t, new BigDecimal("20000.50"));
        assertThat(inicio.get("tipo").asText()).isEqualTo("INICIO");
        assertThat(inicio.get("esperado").isNull()).isTrue();
        assertThat(inicio.get("diferencia").isNull()).isTrue();
        importe(inicio, "dejado", "20000.50");
        // What was charged before is already in the drawer that was just counted.
        JsonNode despues = actual(t);
        assertThat(despues.get("iniciado").asBoolean()).isTrue();
        importe(despues, "inicial", "20000.50");
        importe(despues, "cobros", "0");
        importe(despues, "esperado", "20000.50");
    }

    @Test
    void theClosingComparesTheCountWithTheCashOfThePeriod() throws Exception {
        String t = taller();
        empezar(t, 10000);
        venta(t, new BigDecimal("8000.10"), "EFECTIVO");
        venta(t, 99999, "TRANSFERENCIA");
        anularVenta(t, venta(t, 7777, "EFECTIVO"));
        salida(t, 3000, "ENVIOS", "EFECTIVO", null);
        salida(t, 500, "RETIRO", "EFECTIVO", null);
        salida(t, 88888, "SUELDOS", "TRANSFERENCIA", null);
        anularSalida(t, salida(t, 1234, "ENVIOS", "EFECTIVO", null));

        JsonNode actual = actual(t);
        importe(actual, "cobros", "8000.10");
        importe(actual, "salidas", "3500");
        importe(actual, "anulaciones", "0");
        importe(actual, "esperado", "14500.10");

        JsonNode cierre = node(cerrar(t, con(con(cuenta(new BigDecimal("14000.10")), "dejado", 5000), "nota", "  Falta un vuelto "))
                .andExpect(status().isCreated()));
        assertThat(cierre.get("tipo").asText()).isEqualTo("CIERRE");
        importe(cierre, "inicial", "10000");
        importe(cierre, "cobros", "8000.10");
        importe(cierre, "salidas", "3500");
        importe(cierre, "esperado", "14500.10");
        importe(cierre, "contado", "14000.10");
        importe(cierre, "diferencia", "-500");
        importe(cierre, "dejado", "5000");
        assertThat(cierre.get("nota").asText()).isEqualTo("Falta un vuelto");
        assertThat(cierre.get("registradoPor").asText()).isEqualTo("Admin");
        assertThat(cierre.get("desde").asText()).isNotBlank();

        // The next one starts with what was left, not with what was counted.
        JsonNode siguiente = actual(t);
        importe(siguiente, "inicial", "5000");
        importe(siguiente, "cobros", "0");
        importe(siguiente, "salidas", "0");
        venta(t, 1000, "EFECTIVO");
        importe(cierre(t, 6000), "diferencia", "0");
        assertThat(historial(t)).hasSize(3);
        assertThat(historial(t).get(0).get("inicial").decimalValue()).isEqualByComparingTo("5000");
    }

    @Test
    void whatIsLeftIsTheWholeCountUnlessTheySayLess() throws Exception {
        String t = taller();
        empezar(t, 0);
        venta(t, 100, "EFECTIVO");
        importe(cierre(t, 100), "dejado", "100");
        assertThat(codigo(cerrar(t, con(cuenta(100), "dejado", new BigDecimal("100.01"))).andExpect(status().isBadRequest())))
                .isEqualTo("ARQUEO_DEJADO_INVALIDO");
        importe(node(cerrar(t, con(cuenta(100), "dejado", 0)).andExpect(status().isCreated())), "dejado", "0");
        importe(actual(t), "inicial", "0");
        // More went out than there was: it is shown as it is.
        salida(t, 700, "ENVIOS", "EFECTIVO", null);
        importe(actual(t), "esperado", "-700");
        importe(cierre(t, 0), "diferencia", "700");
    }

    @Test
    void whatIsNotACountIsRefused() throws Exception {
        String t = taller();
        empezar(t, 0);
        for (Object contado : new Object[] {null, -1, new BigDecimal("0.001"), new BigDecimal("100000000"), "abc"}) {
            cerrar(t, cuenta(contado)).andExpect(status().isBadRequest());
            authPost("/api/arqueos/inicio", t, json(cuenta(contado))).andExpect(status().isBadRequest());
        }
        cerrar(t, con(cuenta(1), "operacionId", null)).andExpect(status().isBadRequest());
        cerrar(t, con(cuenta(1), "dejado", -1)).andExpect(status().isBadRequest());
        cerrar(t, con(cuenta(1), "nota", "x".repeat(201))).andExpect(status().isBadRequest());
        assertThat(historial(t)).hasSize(1);
        cerrar(t, con(cuenta(new BigDecimal("99999999.99")), "nota", "x".repeat(200))).andExpect(status().isCreated());
        assertThat(cierre(t, 0).get("nota").isNull()).isTrue();
    }

    @Test
    void severalDaysWithoutClosingGoIntoOneClosing() throws Exception {
        String t = taller();
        empezar(t, 1000);
        venta(t, 200, "EFECTIVO");
        pasan(t, 3);
        venta(t, 30, "EFECTIVO");
        JsonNode cierre = cierre(t, 1230);
        importe(cierre, "cobros", "230");
        importe(cierre, "diferencia", "0");
        assertThat(LocalDateTime.parse(cierre.get("desde").asText())).isBefore(LocalDateTime.parse(cierre.get("hasta").asText()).minusDays(2));
    }

    @Test
    void anExpenseFromBeforeTheClosingWasAlreadyMissingWhenItWasCounted() throws Exception {
        String t = taller();
        empezar(t, 1000);
        cierre(t, 900);
        pasan(t, 2);
        String anteayer = calendar.hoy().minusDays(2).toString();
        String antes = calendar.hoy().minusDays(3).toString();
        String ayer = calendar.hoy().minusDays(1).toString();

        salida(t, 100, "SERVICIOS", "EFECTIVO", antes);
        JsonNode actual = actual(t);
        importe(actual, "salidas", "0");
        importe(actual, "salidasAnteriores", "100");
        importe(actual, "esperado", "900");
        // The day of the closing, or any day after it, is this period.
        salida(t, 10, "SERVICIOS", "EFECTIVO", anteayer);
        salida(t, 5, "SERVICIOS", "EFECTIVO", ayer);
        importe(actual(t), "salidas", "15");
        importe(cierre(t, 885), "diferencia", "0");
    }

    @Test
    void voidingSomethingFromBeforeTheClosingMovesTheCashNow() throws Exception {
        String t = taller();
        empezar(t, 1000);
        long venta = venta(t, 300, "EFECTIVO");
        long transferida = venta(t, 9999, "TRANSFERENCIA");
        long salida = salida(t, 50, "ENVIOS", "EFECTIVO", null);
        cierre(t, 1250);

        anularVenta(t, venta);
        anularVenta(t, transferida);
        JsonNode devuelta = actual(t);
        importe(devuelta, "cobros", "0");
        importe(devuelta, "anulaciones", "-300");
        importe(devuelta, "esperado", "950");
        anularSalida(t, salida);
        importe(actual(t), "anulaciones", "-250");
        JsonNode cierre = cierre(t, 1000);
        importe(cierre, "anulaciones", "-250");
        importe(cierre, "diferencia", "0");
        importe(actual(t), "anulaciones", "0");
        // What was already closed stays as it was.
        importe(historial(t).get(1), "cobros", "300");
    }

    @Test
    void aMovementThatComesInWhileTheOwnerCountsIsNotHidden() throws Exception {
        String t = taller();
        empezar(t, 1000);
        Map<String, Object> pedido = con(cuenta(1000), "esperado", 1000);
        venta(t, 250, "EFECTIVO");
        ResultActions rechazo = cerrar(t, pedido).andExpect(status().isConflict());
        assertThat(codigo(rechazo)).isEqualTo("ARQUEO_CAMBIO");
        assertThat(historial(t)).hasSize(1);
        importe(node(cerrar(t, con(con(pedido, "contado", 1250), "esperado", new BigDecimal("1250.00"))).andExpect(status().isCreated())), "diferencia", "0");
    }

    @Test
    void aRetryReturnsTheSameClosing() throws Exception {
        String t = taller();
        Map<String, Object> inicio = cuenta(1000);
        long primero = idOf(authPost("/api/arqueos/inicio", t, json(inicio)).andExpect(status().isCreated()));
        assertThat(idOf(authPost("/api/arqueos/inicio", t, json(inicio)).andExpect(status().isCreated()))).isEqualTo(primero);
        assertThat(codigo(cerrar(t, inicio).andExpect(status().isConflict()))).isEqualTo("ARQUEO_OPERACION_CONFLICTO");

        Map<String, Object> pedido = con(con(cuenta(1000), "nota", "Todo bien"), "esperado", 1000);
        long id = idOf(cerrar(t, pedido).andExpect(status().isCreated()));
        // The answer was lost and meanwhile someone paid: it is still the same closing.
        venta(t, 1, "EFECTIVO");
        assertThat(idOf(cerrar(t, con(pedido, "dejado", new BigDecimal("1000.00"))).andExpect(status().isCreated()))).isEqualTo(id);
        for (Map<String, Object> distinto : List.of(con(pedido, "contado", 1001), con(pedido, "dejado", 1), con(pedido, "nota", "Otra"))) {
            assertThat(codigo(cerrar(t, distinto).andExpect(status().isConflict()))).isEqualTo("ARQUEO_OPERACION_CONFLICTO");
        }
        assertThat(historial(t)).hasSize(2);
    }

    @Test
    void onlyTheLatestIsVoidedAndThePeriodOpensAgain() throws Exception {
        String t = taller();
        long inicio = empezar(t, 1000).get("id").asLong();
        venta(t, 200, "EFECTIVO");
        long primero = cierre(t, 1200).get("id").asLong();
        venta(t, 30, "EFECTIVO");
        long segundo = cierre(t, 12300).get("id").asLong();

        assertThat(codigo(anular(t, primero).andExpect(status().isConflict()))).isEqualTo("ARQUEO_NO_ES_EL_ULTIMO");
        assertThat(historial(t).findValuesAsText("puedeAnular")).containsExactly("true", "false", "false");
        JsonNode anulado = node(anular(t, segundo).andExpect(status().isOk()));
        assertThat(anulado.get("estado").asText()).isEqualTo("ANULADO");
        assertThat(anulado.get("anuladoPor").asText()).isEqualTo("Admin");
        assertThat(anulado.get("motivoAnulacion").asText()).isEqualTo("Conté mal");
        assertThat(codigo(anular(t, segundo).andExpect(status().isConflict()))).isEqualTo("ARQUEO_YA_ANULADO");

        importe(actual(t), "inicial", "1200");
        importe(cierre(t, 1230), "diferencia", "0");
        assertThat(historial(t)).hasSize(4);

        anular(t, historial(t).get(0).get("id").asLong()).andExpect(status().isOk());
        anular(t, primero).andExpect(status().isOk());
        anular(t, inicio).andExpect(status().isOk());
        assertThat(actual(t).get("iniciado").asBoolean()).isFalse();
    }

    @Test
    void theOwnerStartsAgainAfterALongTime() throws Exception {
        String t = taller();
        empezar(t, 1000);
        venta(t, 50000, "EFECTIVO");
        pasan(t, 60);
        empezar(t, 300);
        importe(actual(t), "esperado", "300");
        assertThat(historial(t).findValuesAsText("tipo")).containsExactly("INICIO", "INICIO");
    }

    @Test
    void whoeverClosesSeesTheAccountAndTheirOwnClosings() throws Exception {
        String admin = taller();
        String ana = empleado(admin, "Ana");
        String beto = empleado(admin, "Beto");
        assertThat(actual(ana).get("iniciado").asBoolean()).isFalse();
        empezar(admin, 1000);
        venta(admin, 50, "EFECTIVO");
        salida(admin, 400, "RETIRO", "EFECTIVO", null);

        JsonNode deAna = actual(ana);
        assertThat(deAna).isEqualTo(actual(admin));
        importe(deAna, "cobros", "50");
        importe(deAna, "salidas", "400");
        importe(deAna, "esperado", "650");

        // What was on their screen is checked too: the difference they save is the one they saw.
        Map<String, Object> pedido = con(cuenta(640), "esperado", 650);
        venta(admin, 5, "EFECTIVO");
        assertThat(codigo(cerrar(ana, pedido).andExpect(status().isConflict()))).isEqualTo("ARQUEO_CAMBIO");
        JsonNode cierre = node(cerrar(ana, con(pedido, "esperado", 655)).andExpect(status().isCreated()));
        importe(cierre, "esperado", "655");
        importe(cierre, "diferencia", "-15");
        assertThat(cierre.get("registradoPor").asText()).isEqualTo("Ana");

        // The next day they still have it, to explain what was missing.
        pasan(admin, 1);
        assertThat(historial(ana)).hasSize(1);
        importe(historial(ana).get(0), "diferencia", "-15");
        assertThat(historial(beto)).isEmpty();
        assertThat(historial(admin)).hasSize(2);
        anular(beto, cierre.get("id").asLong()).andExpect(status().isNotFound());
    }

    @Test
    void whatWasMissingIsMadeUpForWhenItComesBack() throws Exception {
        String admin = taller();
        String ana = empleado(admin, "Ana");
        assertThat(actual(ana).get("diferenciaAcumulada").isNull()).isTrue();
        empezar(admin, 1000);
        importe(actual(ana), "diferenciaAcumulada", "0");
        cierre(ana, 500);
        importe(actual(ana), "diferenciaAcumulada", "-500");
        importe(actual(ana), "esperado", "500");
        pasan(admin, 1);

        // They bring back a part, and then the rest.
        importe(cierre(ana, new BigDecimal("700.50")), "diferencia", "200.50");
        importe(actual(ana), "diferenciaAcumulada", "-299.50");
        JsonNode resto = node(cerrar(ana, con(cuenta(1000), "nota", "Me lo había llevado sin querer")).andExpect(status().isCreated()));
        importe(resto, "diferencia", "299.50");
        importe(actual(ana), "diferenciaAcumulada", "0");

        // A voided one does not count, and starting again leaves it all behind.
        anular(admin, resto.get("id").asLong()).andExpect(status().isOk());
        importe(actual(ana), "diferenciaAcumulada", "-299.50");
        empezar(admin, 700);
        importe(actual(ana), "diferenciaAcumulada", "0");
    }

    @Test
    void anEmployeeVoidsTheirOwnOnlyRightAfter() throws Exception {
        String admin = taller();
        String ana = empleado(admin, "Ana");
        empezar(admin, 0);
        anular(ana, cierre(ana, 1).get("id").asLong()).andExpect(status().isOk());
        long viejo = cierre(ana, 1).get("id").asLong();
        jdbc.update("UPDATE arqueos SET desde = ?, hasta = ? WHERE id = ?",
                LocalDateTime.now().minusMinutes(20), LocalDateTime.now().minusMinutes(11), viejo);
        jdbc.update("UPDATE arqueos SET hasta = ? WHERE tipo = 'INICIO' AND taller_id = ?", LocalDateTime.now().minusMinutes(20), tallerIdFromToken(admin));
        assertThat(codigo(anular(ana, viejo).andExpect(status().isForbidden()))).isEqualTo("ARQUEO_ANULAR_SOLO_ADMIN");
        anular(admin, viejo).andExpect(status().isOk());
    }

    @Test
    void anotherWorkshopHasItsOwnCash() throws Exception {
        String a = taller();
        String b = taller();
        long id = empezar(a, 1000).get("id").asLong();
        venta(a, 500, "EFECTIVO");
        assertThat(actual(b).get("iniciado").asBoolean()).isFalse();
        empezar(b, 7);
        importe(actual(b), "esperado", "7");
        anular(b, id).andExpect(status().isNotFound());
        assertThat(historial(b)).hasSize(1);
    }

    @Test
    void writingNeedsProButThePastStaysReadable() throws Exception {
        String t = taller();
        long id = empezar(t, 10).get("id").asLong();
        configurarSuscripcion(t, PlanType.FREE, EstadoSuscripcion.ACTIVA);
        cerrar(t, cuenta(10)).andExpect(status().isPaymentRequired());
        authPost("/api/arqueos/inicio", t, json(cuenta(10))).andExpect(status().isPaymentRequired());
        anular(t, id).andExpect(status().isPaymentRequired());
        assertThat(historial(t)).hasSize(1);
        assertThat(actual(t).get("iniciado").asBoolean()).isTrue();
        assertThat(node(authGet("/api/suscripcion", t)).at("/funciones/arqueos").isBoolean()).isTrue();
    }
}
