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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What goes out of the workshop: expenses, purchases and withdrawals. Nothing is ever deleted. */
public class SalidasTests extends IntegrationTestBase {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private BusinessCalendar calendar;

    private String taller() throws Exception {
        String u = UUID.randomUUID().toString();
        String token = registrar("Taller Salida " + u, "salida-" + u + "@test.com");
        activarPro(token);
        return token;
    }

    private String empleado(String admin, String nombre) throws Exception {
        String email = "sale-" + UUID.randomUUID() + "@test.com";
        authPost("/api/usuarios", admin, json(Map.of("username", nombre, "email", email, "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail(email);
        return login(email, "secret123");
    }

    private static Map<String, Object> datos(Object monto, String categoria, String detalle) {
        Map<String, Object> body = new HashMap<>(Map.of("operacionId", UUID.randomUUID(), "metodo", "EFECTIVO"));
        body.put("monto", monto);
        body.put("categoria", categoria);
        body.put("detalle", detalle);
        return body;
    }

    private static Map<String, Object> con(Map<String, Object> datos, String campo, Object valor) {
        Map<String, Object> copia = new HashMap<>(datos);
        copia.put(campo, valor);
        return copia;
    }

    private ResultActions registrarSalida(String token, Map<String, Object> datos) throws Exception {
        return authPost("/api/salidas", token, json(datos));
    }

    private JsonNode salida(String token, Map<String, Object> datos) throws Exception {
        return node(registrarSalida(token, datos).andExpect(status().isCreated()));
    }

    private ResultActions anular(String token, long id, String motivo) throws Exception {
        return authPost("/api/salidas/" + id + "/anulacion", token, json(Map.of("motivo", motivo)));
    }

    private JsonNode lista(String token, String filtro) throws Exception {
        return node(authGet("/api/salidas" + filtro, token).andExpect(status().isOk())).get("content");
    }

    private JsonNode resumen(String token, String filtro) throws Exception {
        return node(authGet("/api/salidas/resumen" + filtro, token).andExpect(status().isOk()));
    }

    private static String codigo(ResultActions respuesta) throws Exception {
        return new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(respuesta.andReturn().getResponse().getContentAsString()).path("code").asText();
    }

    private long salidasDe(String token) throws Exception {
        return jdbc.queryForObject("SELECT COUNT(*) FROM salidas WHERE taller_id = ?", Long.class, tallerIdFromToken(token));
    }

    @Test
    void anExpenseKeepsWhatItWasWhenAndWhoRegisteredIt() throws Exception {
        String t = taller();
        JsonNode salida = salida(t, datos(new BigDecimal("18500.50"), "MERCADERIA", "  Módulo A32 de Celular House "));

        assertThat(salida.get("monto").decimalValue()).isEqualByComparingTo("18500.50");
        assertThat(salida.get("categoria").asText()).isEqualTo("MERCADERIA");
        assertThat(salida.get("metodo").asText()).isEqualTo("EFECTIVO");
        assertThat(salida.get("detalle").asText()).isEqualTo("Módulo A32 de Celular House");
        assertThat(salida.get("fecha").asText()).isEqualTo(calendar.hoy().toString());
        assertThat(salida.get("registradaPor").asText()).isEqualTo("Admin");
        assertThat(salida.get("registradaAt").asText()).isNotBlank();
        assertThat(salida.get("estado").asText()).isEqualTo("ACTIVA");
        assertThat(salida.get("puedeAnular").asBoolean()).isTrue();

        assertThat(lista(t, "")).hasSize(1);
        assertThat(node(authGet("/api/salidas/" + salida.get("id").asLong(), t).andExpect(status().isOk())))
                .isEqualTo(lista(t, "").get(0));
    }

    @Test
    void theOwnerWritesDownAnEarlierDayButNeverAFutureOne() throws Exception {
        String t = taller();
        LocalDate hoy = calendar.hoy();
        LocalDate ayer = hoy.minusDays(1);
        salida(t, con(datos(90000, "SERVICIOS", "Alquiler"), "fecha", ayer.toString()));

        assertThat(lista(t, "")).isEmpty();
        assertThat(lista(t, "?desde=" + ayer + "&hasta=" + ayer)).hasSize(1);
        salida(t, con(datos(1, "ENVIOS", null), "fecha", hoy.minusMonths(12).toString()));

        for (String fuera : new String[] {hoy.plusDays(1).toString(), hoy.minusMonths(12).minusDays(1).toString(), "0026-12-24"}) {
            ResultActions rechazo = registrarSalida(t, con(datos(1, "ENVIOS", null), "fecha", fuera)).andExpect(status().isBadRequest());
            assertThat(codigo(rechazo)).as(fuera).isEqualTo("SALIDA_FECHA_INVALIDA");
        }
        registrarSalida(t, con(datos(1, "ENVIOS", null), "fecha", "ayer")).andExpect(status().isBadRequest());
        assertThat(salidasDe(t)).isEqualTo(2);
    }

    @Test
    void whatIsNotAnExpenseIsRefused() throws Exception {
        String t = taller();
        Map<String, Object> buena = datos(100, "ENVIOS", null);
        for (Object monto : new Object[] {null, 0, -5, new BigDecimal("0.001"), new BigDecimal("100000000"), "abc"}) {
            registrarSalida(t, con(buena, "monto", monto)).andExpect(status().isBadRequest());
        }
        registrarSalida(t, con(buena, "categoria", null)).andExpect(status().isBadRequest());
        registrarSalida(t, con(buena, "categoria", "VACACIONES")).andExpect(status().isBadRequest());
        registrarSalida(t, con(buena, "metodo", null)).andExpect(status().isBadRequest());
        registrarSalida(t, con(buena, "operacionId", null)).andExpect(status().isBadRequest());
        registrarSalida(t, con(buena, "detalle", "x".repeat(201))).andExpect(status().isBadRequest());
        // "Other" says nothing by itself.
        registrarSalida(t, datos(100, "OTRO", null)).andExpect(status().isBadRequest());
        registrarSalida(t, datos(100, "OTRO", "   ")).andExpect(status().isBadRequest());
        assertThat(salidasDe(t)).isZero();

        salida(t, datos(new BigDecimal("99999999.99"), "OTRO", "x".repeat(200)));
        assertThat(salida(t, datos(new BigDecimal("0.01"), "ENVIOS", "  ")).get("detalle").isNull()).isTrue();
    }

    @Test
    void aRetryReturnsTheSameExpenseAndOtherDataWithTheSameIdentityIsRefused() throws Exception {
        String t = taller();
        Map<String, Object> pedido = datos(5000, "ENVIOS", "Moto");
        long primera = salida(t, pedido).get("id").asLong();

        assertThat(salida(t, con(pedido, "monto", new BigDecimal("5000.00"))).get("id").asLong()).isEqualTo(primera);
        for (Map<String, Object> distinta : java.util.List.of(con(pedido, "monto", 5001), con(pedido, "metodo", "TARJETA"),
                con(pedido, "categoria", "OTRO"), con(pedido, "detalle", "Correo"),
                con(pedido, "fecha", calendar.hoy().minusDays(1).toString()))) {
            assertThat(codigo(registrarSalida(t, distinta).andExpect(status().isConflict()))).isEqualTo("SALIDA_OPERACION_CONFLICTO");
        }
        assertThat(salidasDe(t)).isEqualTo(1);
        // A voided one is not registered again either.
        anular(t, primera, "Me equivoqué").andExpect(status().isOk());
        assertThat(salida(t, pedido).get("estado").asText()).isEqualTo("ANULADA");
        assertThat(salidasDe(t)).isEqualTo(1);
    }

    @Test
    void theSummaryAddsUpByCategoryAndMethodWithoutTheVoidedOnes() throws Exception {
        String t = taller();
        salida(t, datos(new BigDecimal("1000.10"), "MERCADERIA", null));
        salida(t, con(datos(new BigDecimal("2000.20"), "MERCADERIA", null), "metodo", "TRANSFERENCIA"));
        salida(t, datos(500, "RETIRO", null));
        long anulada = salida(t, datos(99999, "ENVIOS", null)).get("id").asLong();
        anular(t, anulada, "Era de otro día").andExpect(status().isOk());

        JsonNode resumen = resumen(t, "");
        assertThat(resumen.get("desde").asText()).isEqualTo(calendar.hoy().toString());
        assertThat(resumen.get("total").decimalValue()).isEqualByComparingTo("3500.30");
        assertThat(resumen.get("cantidad").asInt()).isEqualTo(3);
        assertThat(resumen.at("/porMetodo/EFECTIVO").decimalValue()).isEqualByComparingTo("1500.10");
        assertThat(resumen.at("/porMetodo/TRANSFERENCIA").decimalValue()).isEqualByComparingTo("2000.20");
        assertThat(resumen.at("/porMetodo/TARJETA").decimalValue()).isEqualByComparingTo("0");
        assertThat(resumen.at("/porCategoria/MERCADERIA").decimalValue()).isEqualByComparingTo("3000.30");
        assertThat(resumen.at("/porCategoria/RETIRO").decimalValue()).isEqualByComparingTo("500");
        assertThat(resumen.at("/porCategoria/ENVIOS").decimalValue()).isEqualByComparingTo("0");
        assertThat(lista(t, "")).hasSize(4);
        assertThat(lista(t, "?categoria=MERCADERIA")).hasSize(2);

        assertThat(resumen(taller(), "").get("total").decimalValue()).isEqualByComparingTo("0");
        LocalDate ayer = calendar.hoy().minusDays(1);
        assertThat(resumen(t, "?desde=" + ayer + "&hasta=" + ayer).get("cantidad").asInt()).isZero();
        authGet("/api/salidas/resumen?desde=0000-01-01", t).andExpect(status().isBadRequest());
    }

    @Test
    void voidingKeepsTheRowAndSaysWhoAndWhy() throws Exception {
        String t = taller();
        long id = salida(t, datos(700, "ENVIOS", null)).get("id").asLong();
        anular(t, id, "  ").andExpect(status().isBadRequest());

        JsonNode anulada = node(anular(t, id, " Cargada dos veces ").andExpect(status().isOk()));
        assertThat(anulada.get("estado").asText()).isEqualTo("ANULADA");
        assertThat(anulada.get("anuladaPor").asText()).isEqualTo("Admin");
        assertThat(anulada.get("motivoAnulacion").asText()).isEqualTo("Cargada dos veces");
        assertThat(anulada.get("anuladaAt").asText()).isNotBlank();
        assertThat(anulada.get("puedeAnular").asBoolean()).isFalse();
        assertThat(codigo(anular(t, id, "otra vez").andExpect(status().isConflict()))).isEqualTo("SALIDA_YA_ANULADA");
        authDelete("/api/salidas/" + id, t).andExpect(status().is4xxClientError());
        assertThat(salidasDe(t)).isEqualTo(1);
    }

    @Test
    void anEmployeeRegistersTodayAndSeesOnlyTheirOwn() throws Exception {
        String admin = taller();
        String ana = empleado(admin, "Ana");
        long deAdmin = salida(admin, datos(50000, "RETIRO", null)).get("id").asLong();
        JsonNode deAna = salida(ana, datos(800, "ENVIOS", "Moto"));

        assertThat(deAna.get("registradaPor").asText()).isEqualTo("Ana");
        assertThat(lista(ana, "")).singleElement().satisfies(salida ->
                assertThat(salida.get("id")).isEqualTo(deAna.get("id")));
        authGet("/api/salidas/" + deAdmin, ana).andExpect(status().isNotFound());
        anular(ana, deAdmin, "x").andExpect(status().isNotFound());
        LocalDate ayer = calendar.hoy().minusDays(1);
        assertThat(codigo(authGet("/api/salidas?desde=" + ayer, ana).andExpect(status().isForbidden()))).isEqualTo("SALIDAS_SOLO_DEL_DIA");
        assertThat(codigo(authGet("/api/salidas/resumen", ana).andExpect(status().isForbidden()))).isEqualTo("SALIDAS_SOLO_ADMIN");

        assertThat(codigo(registrarSalida(ana, con(datos(1, "ENVIOS", null), "fecha", ayer.toString()))
                .andExpect(status().isBadRequest()))).isEqualTo("SALIDA_FECHA_SOLO_HOY");
        for (String delTitular : new String[] {"RETIRO", "SUELDOS"}) {
            assertThat(codigo(registrarSalida(ana, datos(1, delTitular, null)).andExpect(status().isBadRequest())))
                    .isEqualTo("SALIDA_SOLO_TITULAR");
        }
        assertThat(lista(admin, "")).hasSize(2);
    }

    @Test
    void anEmployeeVoidsTheirOwnOnlyRightAfter() throws Exception {
        String admin = taller();
        String ana = empleado(admin, "Ana");
        anular(ana, salida(ana, datos(1, "ENVIOS", null)).get("id").asLong(), "Me equivoqué").andExpect(status().isOk());

        long vieja = salida(ana, datos(1, "ENVIOS", null)).get("id").asLong();
        jdbc.update("UPDATE salidas SET created_at = ? WHERE id = ?", LocalDateTime.now().minusMinutes(11), vieja);
        assertThat(lista(ana, "").findValuesAsText("puedeAnular")).containsOnly("false");
        assertThat(codigo(anular(ana, vieja, "tarde").andExpect(status().isForbidden()))).isEqualTo("SALIDA_ANULAR_SOLO_ADMIN");
        anular(admin, vieja, "La anula el dueño").andExpect(status().isOk());
    }

    @Test
    void anotherWorkshopNeitherSeesNorVoidsThem() throws Exception {
        String a = taller();
        String b = taller();
        Map<String, Object> pedido = datos(10, "ENVIOS", null);
        long id = salida(a, pedido).get("id").asLong();
        authGet("/api/salidas/" + id, b).andExpect(status().isNotFound());
        anular(b, id, "x").andExpect(status().isNotFound());
        assertThat(lista(b, "")).isEmpty();
        // The identity of an operation is per workshop.
        assertThat(salida(b, pedido).get("id").asLong()).isNotEqualTo(id);
    }

    @Test
    void writingNeedsProButThePastStaysReadable() throws Exception {
        String t = taller();
        long id = salida(t, datos(10, "ENVIOS", null)).get("id").asLong();
        configurarSuscripcion(t, PlanType.FREE, EstadoSuscripcion.ACTIVA);
        registrarSalida(t, datos(10, "ENVIOS", null)).andExpect(status().isPaymentRequired());
        anular(t, id, "x").andExpect(status().isPaymentRequired());
        assertThat(lista(t, "")).hasSize(1);
        assertThat(resumen(t, "").get("cantidad").asInt()).isEqualTo(1);
        assertThat(node(authGet("/api/suscripcion", t)).at("/funciones/salidas").isBoolean()).isTrue();
    }

    @Test
    void theOwnersCajaComparesWhatCameInWithWhatWentOut() throws Exception {
        String admin = taller();
        authPost("/api/ventas", admin, json(Map.of("operacionId", UUID.randomUUID(), "metodo", "EFECTIVO",
                "items", java.util.List.of(Map.of("nombre", "Funda", "cantidad", 1, "precio", 10000))))).andExpect(status().isCreated());
        salida(admin, datos(2500, "ENVIOS", null));
        salida(admin, con(datos(9000, "SUELDOS", null), "metodo", "TRANSFERENCIA"));

        JsonNode caja = node(authGet("/api/caja", admin).andExpect(status().isOk()));
        assertThat(caja.get("totalCobrado").decimalValue()).isEqualByComparingTo("10000");
        assertThat(caja.at("/salidas/total").decimalValue()).isEqualByComparingTo("11500");
        assertThat(caja.at("/salidas/cantidad").asInt()).isEqualTo(2);
        assertThat(caja.at("/salidas/porMetodo/EFECTIVO").decimalValue()).isEqualByComparingTo("2500");

        // The switch lets an employee see today's charges; salaries and withdrawals are not part of that.
        String ana = empleado(admin, "Ana");
        jdbc.update("UPDATE talleres SET empleados_ven_caja_del_dia = TRUE WHERE id = ?", tallerIdFromToken(admin));
        JsonNode deAna = node(authGet("/api/caja", ana).andExpect(status().isOk()));
        assertThat(deAna.get("totalCobrado").decimalValue()).isEqualByComparingTo("10000");
        assertThat(deAna.get("salidas").isNull()).isTrue();
    }

    @Test
    void anExpenseDoesNotChangeGanancias() throws Exception {
        String t = taller();
        JsonNode antes = node(authGet("/api/ganancias", t).andExpect(status().isOk()));
        salida(t, datos(5000, "MERCADERIA", null));
        assertThat(node(authGet("/api/ganancias", t).andExpect(status().isOk()))).isEqualTo(antes);
    }
}
