package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The numbers of the report, added up again by another path. Many sales with cents, voided ones, loose items and
 * products without a cost are written down here while they are made; the report, each filter of it, Ganancias and
 * Cobros have to say the same to the cent. The seed is fixed: a failure can be repeated.
 */
class ReporteCuadraTests extends IntegrationTestBase {

    private static final int VENTAS = 120;
    private static final int DIAS = 30;
    private static final String[] CATEGORIAS = {"Fundas", "Cables", null};

    @Autowired private JdbcTemplate jdbc;
    @Autowired private BusinessCalendar calendar;

    private record Vendido(int venta, LocalDate dia, String producto, String categoria, boolean suelto, int cantidad,
                           BigDecimal precio, BigDecimal costo) {
        BigDecimal importe() {
            return precio.multiply(BigDecimal.valueOf(cantidad));
        }
    }

    private static BigDecimal pesos(Random azar, int hasta) {
        return BigDecimal.valueOf(1 + azar.nextInt(hasta * 100), 2);
    }

    private static BigDecimal sumar(List<Vendido> lineas) {
        return lineas.stream().map(Vendido::importe).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal ganancia(List<Vendido> lineas) {
        return lineas.stream().filter(v -> v.costo() != null)
                .map(v -> v.importe().subtract(v.costo().multiply(BigDecimal.valueOf(v.cantidad()))))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static int unidades(List<Vendido> lineas) {
        return lineas.stream().mapToInt(Vendido::cantidad).sum();
    }

    private static void cuadra(JsonNode totales, List<Vendido> lineas) {
        assertThat(totales.get("vendido").decimalValue()).isEqualByComparingTo(sumar(lineas));
        assertThat(totales.get("unidades").asInt()).isEqualTo(unidades(lineas));
        assertThat(totales.get("ventas").asLong()).isEqualTo(lineas.stream().map(Vendido::venta).distinct().count());
        assertThat(totales.get("ganancia").decimalValue()).isEqualByComparingTo(ganancia(lineas));
        assertThat(totales.get("unidadesSinCosto").asInt())
                .isEqualTo(unidades(lineas.stream().filter(v -> v.costo() == null).toList()));
    }

    @Test
    void everyNumberAddsUpToTheCentByAnotherPath() throws Exception {
        Random azar = new Random(20261224);
        String u = UUID.randomUUID().toString();
        String t = registrar("Taller Cuadra " + u, "cuadra-" + u + "@test.com");
        activarPro(t);
        LocalDate hoy = calendar.hoy();

        List<Long> ids = new ArrayList<>();
        List<BigDecimal> costos = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            BigDecimal costo = i % 4 == 3 ? null : pesos(azar, 5000);
            Map<String, Object> body = new HashMap<>(Map.of("nombre", "Producto " + i, "precio", 1000, "stock", 9000));
            if (CATEGORIAS[i % 3] != null) body.put("categoria", CATEGORIAS[i % 3]);
            if (costo != null) body.put("costo", costo);
            ids.add(idOf(authPost("/api/inventario", t, json(body)).andExpect(status().isCreated())));
            costos.add(costo);
        }

        List<Vendido> libro = new ArrayList<>();
        for (int venta = 0; venta < VENTAS; venta++) {
            LocalDate dia = hoy.minusDays(1 + azar.nextInt(DIAS));
            List<Map<String, Object>> items = new ArrayList<>();
            List<Vendido> suyas = new ArrayList<>();
            for (int i = 0, lineas = 1 + azar.nextInt(4); i < lineas; i++) {
                int cual = azar.nextInt(11);
                int cantidad = 1 + azar.nextInt(5);
                BigDecimal precio = pesos(azar, 20000);
                boolean suelto = cual >= 9;
                Map<String, Object> item = new HashMap<>(Map.of("cantidad", cantidad, "precio", precio));
                item.put(suelto ? "nombre" : "articuloId", suelto ? "Suelto " + cual : ids.get(cual));
                items.add(item);
                suyas.add(new Vendido(venta, dia, suelto ? "Suelto " + cual : "Producto " + cual,
                        suelto ? null : CATEGORIAS[cual % 3], suelto, cantidad, precio, suelto ? null : costos.get(cual)));
            }
            long id = idOf(authPost("/api/ventas", t, json(Map.of("operacionId", UUID.randomUUID(), "metodo", "EFECTIVO",
                    "items", items))).andExpect(status().isCreated()));
            var momento = calendar.inicioDelDia(dia).plusSeconds(azar.nextInt(86_400)); // any second, first and last included
            jdbc.update("UPDATE ventas SET created_at = ? WHERE id = ?", momento, id);
            jdbc.update("UPDATE cobros SET created_at = ? WHERE venta_id = ?", momento, id);
            if (azar.nextInt(6) == 0) {
                authPost("/api/ventas/" + id + "/anulacion", t, json(Map.of("motivo", "error", "devolverStock",
                        azar.nextBoolean()))).andExpect(status().isOk());
            } else {
                libro.addAll(suyas);
            }
        }

        LocalDate desde = hoy.minusDays(12);
        LocalDate hasta = hoy.minusDays(3);
        String periodo = "?desde=" + desde + "&hasta=" + hasta;
        List<Vendido> suyo = libro.stream().filter(v -> !v.dia().isBefore(desde) && !v.dia().isAfter(hasta)).toList();
        JsonNode r = node(authGet("/api/reportes/productos" + periodo, t).andExpect(status().isOk()));
        assertThat(suyo).hasSizeGreaterThan(40);
        cuadra(r.get("totales"), suyo);

        LocalDate antes = desde.minusDays(10);
        cuadra(r.at("/anterior/totales"), libro.stream()
                .filter(v -> !v.dia().isBefore(antes) && v.dia().isBefore(desde)).toList());

        BigDecimal porDia = BigDecimal.ZERO;
        for (JsonNode dia : r.get("dias")) {
            List<Vendido> delDia = suyo.stream().filter(v -> v.dia().toString().equals(dia.get("fecha").asText())).toList();
            assertThat(dia.get("vendido").decimalValue()).isEqualByComparingTo(sumar(delDia));
            assertThat(dia.get("unidades").asInt()).isEqualTo(unidades(delDia));
            porDia = porDia.add(dia.get("vendido").decimalValue());
        }
        assertThat(porDia).isEqualByComparingTo(sumar(suyo));

        assertThat(r.get("productos").findValuesAsText("nombre"))
                .containsExactlyInAnyOrderElementsOf(suyo.stream().map(Vendido::producto).distinct().toList());
        for (JsonNode producto : r.get("productos")) {
            List<Vendido> propias = suyo.stream().filter(v -> v.producto().equals(producto.get("nombre").asText())).toList();
            assertThat(producto.get("vendido").decimalValue()).isEqualByComparingTo(sumar(propias));
            assertThat(producto.get("unidades").asInt()).isEqualTo(unidades(propias));
        }

        // Each filter alone, and all of them together with the loose items: nothing is lost and nothing counts twice.
        BigDecimal partes = sumar(suyo.stream().filter(Vendido::suelto).toList());
        for (String categoria : CATEGORIAS) {
            JsonNode una = node(authGet("/api/reportes/productos" + periodo
                    + (categoria == null ? "&sinCategoria=true" : "&categoria=" + categoria), t).andExpect(status().isOk()));
            cuadra(una.get("totales"), suyo.stream()
                    .filter(v -> !v.suelto() && Objects.equals(categoria, v.categoria())).toList());
            partes = partes.add(una.at("/totales/vendido").decimalValue());
        }
        assertThat(partes).isEqualByComparingTo(sumar(suyo));

        // The other tabs of Números, which have their own queries.
        JsonNode ventas = node(authGet("/api/ganancias" + periodo, t).andExpect(status().isOk())).get("ventas");
        assertThat(ventas.get("total").decimalValue()).isEqualByComparingTo(sumar(suyo));
        assertThat(ventas.get("ganancia").decimalValue()).isEqualByComparingTo(ganancia(suyo));
        assertThat(ventas.get("cantidad").asLong()).isEqualTo(r.at("/totales/ventas").asLong());
        assertThat(node(authGet("/api/caja" + periodo, t).andExpect(status().isOk())).get("totalCobrado").decimalValue())
                .isEqualByComparingTo(sumar(suyo));
        authGet("/api/reportes/reposicion", t).andExpect(status().isOk());
    }
}
