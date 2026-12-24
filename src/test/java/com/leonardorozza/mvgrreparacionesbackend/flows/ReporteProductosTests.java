package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The product report over real sales: what counts, what does not, the filters and who can see it. */
@TestPropertySource(properties = "app.reportes.inicio-historial=2020-01-01")
class ReporteProductosTests extends IntegrationTestBase {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private BusinessCalendar calendar;

    private String taller() throws Exception {
        String u = UUID.randomUUID().toString();
        String token = registrar("Taller Reporte " + u, "reporte-" + u + "@test.com");
        activarPro(token);
        return token;
    }

    private long articulo(String t, String nombre, String categoria, int precio, Integer costo, int stock) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("nombre", nombre, "precio", precio, "stock", stock));
        if (categoria != null) body.put("categoria", categoria);
        if (costo != null) body.put("costo", costo);
        return idOf(authPost("/api/inventario", t, json(body)).andExpect(status().isCreated()));
    }

    private static Map<String, Object> linea(long articulo, int cantidad, int precio) {
        return Map.of("articuloId", articulo, "cantidad", cantidad, "precio", precio);
    }

    private static Map<String, Object> suelto(String nombre, int cantidad, int precio) {
        return Map.of("nombre", nombre, "cantidad", cantidad, "precio", precio);
    }

    @SafeVarargs
    private long vender(String t, LocalDate dia, Map<String, Object>... items) throws Exception {
        long id = idOf(authPost("/api/ventas", t, json(Map.of(
                "operacionId", UUID.randomUUID(), "metodo", "EFECTIVO", "items", List.of(items)))).andExpect(status().isCreated()));
        // 23:30 of that business day: a sale at night belongs to the day the workshop lived.
        jdbc.update("UPDATE ventas SET created_at = ? WHERE id = ?", calendar.inicioDelDia(dia.plusDays(1)).minusMinutes(30), id);
        return id;
    }

    private JsonNode reporte(String t, LocalDate desde, LocalDate hasta, String filtros) throws Exception {
        return node(authGet("/api/reportes/productos?desde=" + desde + "&hasta=" + hasta + filtros, t).andExpect(status().isOk()));
    }

    private static JsonNode producto(JsonNode reporte, String nombre) {
        for (JsonNode p : reporte.get("productos")) {
            if (p.get("nombre").asText().equals(nombre)) return p;
        }
        throw new AssertionError(nombre + " is not in " + reporte.get("productos"));
    }

    private long usarEnReparacion(String t, long articulo, int cantidad) throws Exception {
        long orden = node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "1177001", "equipoMarca", "Motorola", "equipoModelo", "G60",
                "descripcionProblema", "no carga"))).andExpect(status().isCreated())).at("/reparacion/id").asLong();
        return idOf(authPost("/api/repuestos", t, json(Map.of("nombre", "P", "precio", 5000, "reparacionId", orden,
                "articuloId", articulo, "cantidad", cantidad))).andExpect(status().isCreated()));
    }

    @Test
    void whatWasSoldIsRankedAndAddedUp() throws Exception {
        String t = taller();
        LocalDate hoy = calendar.hoy();
        LocalDate ayer = hoy.minusDays(1);
        long funda = articulo(t, "Funda", "Fundas", 8000, 3000, 50);
        long cable = articulo(t, "Cable", "Cables", 5000, null, 50);
        vender(t, ayer, linea(funda, 3, 8000), linea(cable, 1, 5000));
        vender(t, hoy, linea(funda, 2, 7000), suelto("Vidrio Templado", 1, 4000));
        vender(t, hoy, suelto("vidrio templado", 1, 4000));
        long anulada = vender(t, hoy, linea(cable, 9, 5000));
        authPost("/api/ventas/" + anulada + "/anulacion", t, json(Map.of("motivo", "error", "devolverStock", true)))
                .andExpect(status().isOk());
        vender(t, ayer.minusDays(5), linea(cable, 7, 5000));

        JsonNode r = reporte(t, ayer, hoy, "");

        JsonNode total = r.get("totales");
        assertThat(total.get("ventas").asInt()).isEqualTo(3);
        assertThat(total.get("unidades").asInt()).isEqualTo(8);
        assertThat(total.get("vendido").decimalValue()).isEqualByComparingTo("51000"); // 24000+5000 + 14000+4000 + 4000
        assertThat(total.get("ganancia").decimalValue()).isEqualByComparingTo("23000"); // 3x5000 + 2x4000
        assertThat(total.get("unidadesSinCosto").asInt()).isEqualTo(3);

        assertThat(r.get("productos")).hasSize(3);
        JsonNode primero = r.get("productos").get(0);
        assertThat(primero.get("nombre").asText()).isEqualTo("Funda");
        assertThat(primero.get("unidades").asInt()).isEqualTo(5);
        assertThat(primero.get("vendido").decimalValue()).isEqualByComparingTo("38000");
        assertThat(primero.get("stock").asInt()).isEqualTo(45);
        assertThat(primero.get("categoria").asText()).isEqualTo("Fundas");
        JsonNode suelto = r.get("productos").get(1);
        assertThat(suelto.get("unidades").asInt()).isEqualTo(2);
        assertThat(suelto.get("articuloId").isNull()).isTrue();
        assertThat(suelto.get("stock").isNull()).isTrue();
        assertThat(producto(r, "Cable").get("ganancia").isNull()).isTrue();

        assertThat(r.get("dias")).hasSize(2);
        assertThat(r.get("dias").get(0).get("fecha").asText()).isEqualTo(ayer.toString());
        assertThat(r.get("dias").get(0).get("vendido").decimalValue()).isEqualByComparingTo("29000");
        assertThat(r.get("dias").get(1).get("unidades").asInt()).isEqualTo(4);
    }

    @Test
    void itIsComparedWithThePeriodBefore() throws Exception {
        String t = taller();
        LocalDate hasta = calendar.hoy().withDayOfMonth(1).minusDays(3); // inside one month and not starting on day 1
        LocalDate desde = hasta.minusDays(6);
        vender(t, hasta, suelto("Cable", 3, 1000));
        vender(t, desde.minusDays(1), suelto("Cable", 2, 1000));
        vender(t, desde.minusDays(8), suelto("Cable", 50, 1000)); // out of both

        JsonNode anterior = reporte(t, desde, hasta, "").get("anterior");
        assertThat(anterior.get("desde").asText()).isEqualTo(desde.minusDays(7).toString());
        assertThat(anterior.get("hasta").asText()).isEqualTo(desde.minusDays(1).toString());
        assertThat(anterior.get("totales").get("vendido").decimalValue()).isEqualByComparingTo("2000");
        assertThat(anterior.get("totales").get("ganancia").isNull()).isTrue();
    }

    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    @Test
    void aPeriodInProgressIsComparedUpToTheSameTimeOfTheDay() throws Exception {
        String t = taller();
        LocalDate hoy = calendar.hoy();
        LocalDate ayer = hoy.minusDays(1);
        vender(t, hoy.minusDays(40), suelto("Cable", 1, 1000)); // it has been selling for long enough
        long temprano = vender(t, ayer, suelto("Cable", 2, 1000));
        long tarde = vender(t, ayer, suelto("Cable", 50, 1000));
        jdbc.update("UPDATE ventas SET created_at = ? WHERE id = ?", calendar.inicioDelDia(ayer), temprano);
        jdbc.update("UPDATE ventas SET created_at = ? WHERE id = ?", calendar.inicioDelDia(hoy).minusNanos(1_000_000), tarde);

        JsonNode r = reporte(t, hoy, hoy, "");
        assertThat(r.get("enCurso").asBoolean()).isTrue();
        assertThat(r.get("calculado").asText().substring(11, 16)).isBetween(
                calendar.ahora().minusMinutes(1).format(HORA), calendar.ahora().format(HORA));
        // Yesterday's last sale has not "happened" yet at this time of the day.
        assertThat(r.at("/anterior/totales/unidades").asInt()).isEqualTo(2);

        JsonNode cerrado = reporte(t, ayer, ayer, "");
        assertThat(cerrado.get("enCurso").asBoolean()).isFalse();
        assertThat(cerrado.at("/totales/unidades").asInt()).isEqualTo(52);
    }

    @Test
    void aPeriodFromBeforeTheWorkshopSoldIsNotOneToCompareWith() throws Exception {
        String t = taller();
        LocalDate ayer = calendar.hoy().minusDays(1);
        LocalDate desde = ayer.minusDays(6);
        assertThat(reporte(t, desde, ayer, "").get("ventasDesde").isNull()).isTrue();

        long prueba = vender(t, ayer.minusDays(60), suelto("Prueba", 1, 1000));
        authPost("/api/ventas/" + prueba + "/anulacion", t, json(Map.of("motivo", "prueba", "devolverStock", false)))
                .andExpect(status().isOk());
        vender(t, desde.minusDays(3), suelto("Cable", 1, 1000)); // half way through the period before
        JsonNode r = reporte(t, desde, ayer, "");
        // The voided one is a test: the history starts with the first sale that counts.
        assertThat(r.get("ventasDesde").asText()).isEqualTo(desde.minusDays(3).toString());
        assertThat(r.at("/anterior/completo").asBoolean()).isFalse();

        vender(t, desde.minusDays(7), suelto("Cable", 1, 1000));
        assertThat(reporte(t, desde, ayer, "").at("/anterior/completo").asBoolean()).isTrue();
    }

    @Test
    void theFiltersScopeEveryNumber() throws Exception {
        String t = taller();
        LocalDate hoy = calendar.hoy();
        long funda = articulo(t, "Funda", "Fundas", 8000, 3000, 50);
        long cable = articulo(t, "Cable", "Cables", 5000, 1000, 50);
        long pin = articulo(t, "Pin", null, 1000, 100, 50);
        vender(t, hoy, linea(funda, 1, 8000), linea(cable, 2, 5000), linea(pin, 3, 1000), suelto("Sticker", 4, 500));

        JsonNode fundas = reporte(t, hoy, hoy, "&categoria=Fundas");
        assertThat(fundas.get("productos")).hasSize(1);
        assertThat(fundas.at("/totales/vendido").decimalValue()).isEqualByComparingTo("8000");
        assertThat(fundas.at("/totales/ventas").asInt()).isEqualTo(1);
        assertThat(fundas.at("/dias/0/vendido").decimalValue()).isEqualByComparingTo("8000");

        assertThat(reporte(t, hoy, hoy, "&articuloId=" + cable).at("/totales/unidades").asInt()).isEqualTo(2);
        JsonNode sin = reporte(t, hoy, hoy, "&sinCategoria=true");
        assertThat(sin.get("productos")).hasSize(1);
        assertThat(sin.at("/productos/0/nombre").asText()).isEqualTo("Pin"); // a loose item is not an article without a category
        authGet("/api/reportes/productos?desde=" + hoy + "&hasta=" + hoy + "&categoria=Fundas&sinCategoria=true", t)
                .andExpect(status().isBadRequest());
    }

    @Test
    void whatRepairsUsedIsCountedApartAndWhatCameBackIsNot() throws Exception {
        String t = taller();
        LocalDate hoy = calendar.hoy();
        long modulo = articulo(t, "Módulo A10", "Pantallas", 40000, 20000, 10);
        long pin = articulo(t, "Pin", null, 1000, 100, 10);
        usarEnReparacion(t, modulo, 3);
        long quitado = usarEnReparacion(t, pin, 2);
        authDelete("/api/repuestos/" + quitado, t).andExpect(status().isNoContent());

        JsonNode r = reporte(t, hoy, hoy, "");
        assertThat(r.get("productos")).hasSize(1);
        JsonNode p = r.get("productos").get(0);
        assertThat(p.get("nombre").asText()).isEqualTo("Módulo A10");
        assertThat(p.get("enReparaciones").asInt()).isEqualTo(3);
        assertThat(p.get("unidades").asInt()).isZero();
        assertThat(r.at("/totales/vendido").decimalValue()).isEqualByComparingTo("0");
    }

    private void mover(String t, long articulo, String tipo, LocalDate dia) throws Exception {
        jdbc.update("UPDATE movimientos_stock SET created_at = ? WHERE taller_id = ? AND articulo_id = ? AND tipo = ?",
                calendar.inicioDelDia(dia), tallerIdFromToken(t), articulo, tipo);
    }

    @Test
    void whatToBuyAgainComesFromTheHistoryOfTheArticle() throws Exception {
        String t = taller();
        LocalDate hoy = calendar.hoy();
        long funda = articulo(t, "Funda", "Fundas", 8000, 3000, 40);
        long lento = articulo(t, "Cargador", "Cables", 9000, 2000, 100);
        long pin = articulo(t, "Pin", null, 1000, null, 1);
        long quieto = articulo(t, "Auricular", null, 5000, 1500, 6);
        long nuevo = articulo(t, "Recién cargado", null, 5000, 1500, 6);
        jdbc.update("UPDATE articulos SET stock_minimo = 2 WHERE id = ?", pin);
        // The workshop sells since the first one; the three days of the articles are moved into the window below.
        for (int i = 0; i < 3; i++) {
            vender(t, hoy.minusDays(80 + i), linea(funda, 10, 8000), linea(lento, 1, 9000));
        }
        for (long articulo : new long[]{funda, lento, pin, quieto}) {
            jdbc.update("UPDATE articulos SET created_at = ? WHERE id = ?", calendar.inicioDelDia(hoy.minusDays(90)), articulo);
            mover(t, articulo, "STOCK_INICIAL", hoy.minusDays(90));
            repartirVentas(t, articulo, hoy.minusDays(30));
        }

        JsonNode r = node(authGet("/api/reportes/reposicion?demora=7", t).andExpect(status().isOk()));
        assertThat(r.get("dias").asInt()).isEqualTo(60);
        assertThat(r.get("comprar").findValuesAsText("nombre")).containsExactly("Pin", "Funda");
        assertThat(r.get("comprar").findValuesAsText("prioridad")).containsExactly("ALTA", "BAJA");

        JsonNode minimo = r.at("/comprar/0");
        assertThat(minimo.get("motivo").asText()).isEqualTo("MINIMO");
        assertThat(minimo.get("comprarEl").asText()).isEqualTo(hoy.toString());
        assertThat(minimo.get("cantidad").isNull()).isTrue();

        // 30 in 60 days, 10 left: gone in 20 days, ordered 7 before. One month is 15 units at 3000.
        JsonNode ritmo = r.at("/comprar/1");
        assertThat(ritmo.get("motivo").asText()).isEqualTo("RITMO");
        assertThat(ritmo.get("porMes").decimalValue()).isEqualByComparingTo("15");
        assertThat(ritmo.get("seAcaba").asText()).isEqualTo(hoy.plusDays(20).toString());
        assertThat(ritmo.get("comprarEl").asText()).isEqualTo(hoy.plusDays(13).toString());
        assertThat(ritmo.get("cantidad").asInt()).isEqualTo(15);
        assertThat(r.get("costoTotal").decimalValue()).isEqualByComparingTo("45000");
        assertThat(r.get("sinCosto").asInt()).isEqualTo(1);
        assertThat(r.get("masAdelante").asInt()).isEqualTo(1);
        assertThat(r.get("faltanDatos").asInt()).isZero();

        // The new one has not been there long enough to be called still.
        assertThat(r.get("quietosDesde").isNull()).isTrue();
        assertThat(r.get("quietos").findValuesAsText("nombre")).containsExactly("Auricular", "Pin");
        assertThat(r.get("quietosCantidad").asInt()).isEqualTo(2);
        assertThat(r.get("quietosCosto").decimalValue()).isEqualByComparingTo("9000");
        assertThat(r.get("quietosSinCosto").asInt()).isEqualTo(1);
        assertThat(nuevo).isPositive();

        JsonNode soloFundas = node(authGet("/api/reportes/reposicion?categoria=Fundas", t).andExpect(status().isOk()));
        assertThat(soloFundas.get("comprar").findValuesAsText("nombre")).containsExactly("Funda");
        assertThat(soloFundas.get("quietos")).isEmpty();
        authGet("/api/reportes/reposicion?demora=91", t).andExpect(status().isBadRequest());
    }

    /** One sale per day, ending on {@code ultimo}. */
    private void repartirVentas(String t, long articulo, LocalDate ultimo) throws Exception {
        List<Long> ids = jdbc.queryForList("SELECT id FROM movimientos_stock WHERE taller_id = ? AND articulo_id = ?"
                + " AND tipo = 'VENTA' ORDER BY id DESC", Long.class, tallerIdFromToken(t), articulo);
        for (int i = 0; i < ids.size(); i++) {
            jdbc.update("UPDATE movimientos_stock SET created_at = ? WHERE id = ?", calendar.inicioDelDia(ultimo.minusDays(i)), ids.get(i));
        }
    }

    @Test
    void anOldArticleThatJustGotStockIsNotCalledStill() throws Exception {
        String t = taller();
        LocalDate hoy = calendar.hoy();
        long viejo = articulo(t, "Viejo", null, 5000, 1500, 6);
        long recienLlegado = articulo(t, "Recién llegado", null, 5000, 1500, 6);
        vender(t, hoy.minusDays(80), suelto("Cable", 1, 1000));
        jdbc.update("UPDATE articulos SET created_at = ? WHERE taller_id = ?",
                calendar.inicioDelDia(hoy.minusDays(90)), tallerIdFromToken(t));
        mover(t, viejo, "STOCK_INICIAL", hoy.minusDays(90));
        mover(t, recienLlegado, "STOCK_INICIAL", hoy.minusDays(4)); // four days on the shelf
        JsonNode r = node(authGet("/api/reportes/reposicion", t).andExpect(status().isOk()));
        assertThat(r.get("quietos").findValuesAsText("nombre")).containsExactly("Viejo");
    }

    @Test
    void aWorkshopThatStartedToSellThisWeekIsNotToldWhatDoesNotMove() throws Exception {
        String t = taller();
        LocalDate hoy = calendar.hoy();
        articulo(t, "Auricular", null, 5000, 1500, 6);
        vender(t, hoy.minusDays(3), suelto("Cable", 5, 1000));
        jdbc.update("UPDATE articulos SET created_at = ? WHERE taller_id = ?",
                calendar.inicioDelDia(hoy.minusDays(90)), tallerIdFromToken(t));
        JsonNode r = node(authGet("/api/reportes/reposicion", t).andExpect(status().isOk()));
        assertThat(r.get("quietos")).isEmpty();
        assertThat(r.get("quietosDesde").asText()).isEqualTo(hoy.plusDays(27).toString());
    }

    @Test
    void onlyAnAdminOfTheWorkshopSeesIt() throws Exception {
        String t = taller();
        LocalDate hoy = calendar.hoy();
        vender(t, hoy, suelto("Cable", 1, 1000));
        String email = "reporte-emp-" + UUID.randomUUID() + "@test.com";
        authPost("/api/usuarios", t, json(Map.of("username", "empleado", "email", email, "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail(email);
        String empleado = login(email, "secret123");
        String url = "/api/reportes/productos?desde=" + hoy + "&hasta=" + hoy;
        authGet(url, empleado).andExpect(status().isForbidden());
        authGet("/api/reportes/reposicion", empleado).andExpect(status().isForbidden());
        assertThat(node(authGet(url, taller()).andExpect(status().isOk())).get("productos")).isEmpty();
        authGet("/api/reportes/productos?desde=" + hoy + "&hasta=" + hoy.plusDays(1), t).andExpect(status().isBadRequest());
    }
}
