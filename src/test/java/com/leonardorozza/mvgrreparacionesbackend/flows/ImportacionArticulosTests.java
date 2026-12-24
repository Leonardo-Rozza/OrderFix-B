package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.importacion.Excel;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** From the file the workshop has to its articles: propose, review and store, in that order. */
class ImportacionArticulosTests extends IntegrationTestBase {

    private static final String URL = "/api/inventario/importacion";
    private static final Object[] TITULOS = {"Artículo", "Costo", "Stock", "Precio venta", "Código", "Rubro", "Proveedor"};

    @Autowired private JdbcTemplate jdbc;

    private String taller() throws Exception {
        String u = UUID.randomUUID().toString();
        String t = registrar("Taller " + u, "excel-" + u + "@test.com");
        activarPro(t);
        jdbc.update("UPDATE talleres SET recargo = 40, dolar_propio = 1500, dolar_propio_fecha = CURRENT_DATE WHERE id = ?",
                tallerIdFromToken(t));
        return t;
    }

    private static Map<String, Object> columnas(Object... cambios) {
        Map<String, Object> m = new HashMap<>(Map.of("hoja", 0, "nombre", 0, "costo", 1, "stock", 2, "precio", 3,
                "codigo", 4, "categoria", 5, "moneda", "ARS", "cambiarPrecio", false));
        for (int i = 0; i < cambios.length; i += 2) m.put((String) cambios[i], cambios[i + 1]);
        return m;
    }

    private ResultActions enviar(String t, String paso, byte[] archivo, Map<String, Object> opciones) throws Exception {
        var pedido = multipart(URL + paso).file(new MockMultipartFile("file", "lista.xlsx", null, archivo));
        if (opciones != null) {
            pedido.file(new MockMultipartFile("opciones", "", MediaType.APPLICATION_JSON_VALUE, json(opciones).getBytes("UTF-8")));
        }
        return mvc.perform(pedido.header("Authorization", "Bearer " + t));
    }

    private JsonNode ok(ResultActions r) throws Exception {
        return node(r.andExpect(status().isOk()));
    }

    private JsonNode articulo(String t, String nombre) throws Exception {
        JsonNode lista = node(authGet("/api/inventario?size=100&q=" + nombre, t)).get("content");
        assertThat(lista).as(nombre).hasSize(1);
        return lista.get(0);
    }

    private long crear(String t, Map<String, Object> datos) throws Exception {
        return idOf(authPost("/api/inventario", t, json(datos)).andExpect(status().isCreated()));
    }

    @Test
    void readingProposesTheColumnsWithExamplesAndStoresNothing() throws Exception {
        String t = taller();
        JsonNode r = ok(enviar(t, "/lectura", Excel.con(TITULOS, new Object[]{"Funda", 1500.5, 3, 2500, "F1", "Fundas", "Sur"}), null));
        assertThat(r.get("hojas").get(0).asText()).isEqualTo("Hoja 1");
        assertThat(r.get("filas").asInt()).isEqualTo(1);
        assertThat(r.get("columnas")).hasSize(7);
        assertThat(r.at("/columnas/6/titulo").asText()).isEqualTo("Proveedor");
        assertThat(r.at("/columnas/1/ejemplos/0").asText()).isEqualTo("1500,5");
        assertThat(r.at("/propuesta/nombre").asInt()).isZero();
        assertThat(r.at("/propuesta/precio").asInt()).isEqualTo(3);
        assertThat(node(authGet("/api/inventario", t)).get("content")).isEmpty();
    }

    @Test
    void reviewSaysWhatWouldHappenAndConfirmingDoesExactlyThat() throws Exception {
        String t = taller();
        crear(t, Map.of("nombre", "Cable  USB", "precio", 2000, "costo", 1000, "stock", 7));
        crear(t, Map.of("nombre", "Vidrio", "precio", 900, "costo", 500, "stock", 1));
        byte[] archivo = Excel.con(TITULOS,
                new Object[]{"Funda", "$ 1.500", 3, 2500, "F1", "Fundas"},
                new Object[]{"Cargador", 10000},                                  // no price: the suggested one
                new Object[]{"CABLE usb", 1200, 99, 5000},                          // it exists: only its cost
                new Object[]{"vidrio", 500},                                       // nothing new
                new Object[]{"Pin", "consultar"},
                new Object[]{"funda", 1600, null, null, "F1"},
                new Object[]{null, 300},
                new Object[]{"Módulo", 0, -2});
        JsonNode r = ok(enviar(t, "/revision", archivo, columnas()));
        assertThat(r.get("filas").findValuesAsText("estado")).containsExactly(
                "NUEVO", "NUEVO", "CAMBIA", "IGUAL", "PROBLEMA", "PROBLEMA", "PROBLEMA", "PROBLEMA");
        assertThat(r.get("filas").findValuesAsText("fila")).containsExactly("2", "3", "4", "5", "6", "7", "8", "9");
        assertThat(r.at("/filas/1/precio").decimalValue()).isEqualByComparingTo("14000");
        assertThat(r.at("/filas/1/precioSugerido").asBoolean()).isTrue();
        assertThat(r.at("/filas/2/costoAntes").decimalValue()).isEqualByComparingTo("1000");
        assertThat(r.at("/filas/4/motivo").asText()).contains("costo", "consultar");
        assertThat(r.at("/filas/5/motivo").asText()).contains("fila 2");
        assertThat(node(authGet("/api/inventario?size=50", t)).get("content")).hasSize(2);

        JsonNode hecho = ok(enviar(t, "", archivo, columnas()));
        assertThat(hecho.get("nuevos").asInt()).isEqualTo(2);
        assertThat(hecho.get("cambiados").asInt()).isEqualTo(1);
        assertThat(hecho.get("iguales").asInt()).isEqualTo(1);
        assertThat(hecho.get("problemas").asInt()).isEqualTo(4);

        JsonNode funda = articulo(t, "Funda");
        assertThat(funda.get("costo").decimalValue()).isEqualByComparingTo("1500");
        assertThat(funda.get("precio").decimalValue()).isEqualByComparingTo("2500");
        assertThat(funda.get("stock").asInt()).isEqualTo(3);
        assertThat(funda.get("sku").asText()).isEqualTo("F1");
        assertThat(funda.get("categoria").asText()).isEqualTo("Fundas");
        JsonNode cable = articulo(t, "Cable");
        assertThat(cable.get("costo").decimalValue()).isEqualByComparingTo("1200");
        assertThat(cable.get("precio").decimalValue()).isEqualByComparingTo("2000");
        assertThat(cable.get("stock").asInt()).isEqualTo(7);
        assertThat(node(authGet("/api/inventario/" + funda.get("id").asLong() + "/movimientos", t)).at("/content/0/tipo").asText())
                .isEqualTo("STOCK_INICIAL");

        // The same file again adds nothing: no duplicates, no doubled stock.
        JsonNode otraVez = ok(enviar(t, "", archivo, columnas()));
        assertThat(otraVez.get("nuevos").asInt()).isZero();
        assertThat(otraVez.get("cambiados").asInt()).isZero();
        assertThat(articulo(t, "Funda").get("stock").asInt()).isEqualTo(3);
    }

    @Test
    void aListWrittenInDollarsIsProposedInDollarsAndItsPesosAreNotTakenForThem() throws Exception {
        String t = taller();
        byte[] archivo = Excel.con(TITULOS, new Object[]{"Módulo", "US$ 22,5"}, new Object[]{"Pin", "u$s 4"},
                new Object[]{"Flex", "$ 3.500"}, new Object[]{"Glass", "900 pesos"}, new Object[]{"Tapa", "USD 6"});
        assertThat(ok(enviar(t, "/lectura", archivo, null)).at("/propuesta/moneda").asText()).isEqualTo("USD");
        JsonNode r = ok(enviar(t, "/revision", archivo, columnas("moneda", "USD")));
        assertThat(r.get("filas").findValuesAsText("estado")).containsExactly("NUEVO", "NUEVO", "PROBLEMA", "PROBLEMA", "NUEVO");
        assertThat(r.at("/filas/0/costoUsd").decimalValue()).isEqualByComparingTo("22.5");
        assertThat(r.at("/filas/2/motivo").asText()).isEqualTo("El costo está en pesos ($ 3.500) y elegiste dólares.");
        // Without the sign in any cell, the person's answer is what counts.
        assertThat(ok(enviar(t, "/revision", Excel.con(TITULOS, new Object[]{"Módulo", "$ 22,5"}), columnas("moneda", "USD")))
                .at("/filas/0/costoUsd").decimalValue()).isEqualByComparingTo("22.5");
    }

    /** A real list: almost nothing in it can be used, and nothing doubtful gets in. */
    @Test
    void fromAMessOnlyWhatIsClearIsStored() throws Exception {
        String t = taller();
        byte[] archivo = Excel.con(new Object[]{"LISTA NUEVA (la buena)"}, new Object[]{},
                new Object[]{"Repuesto", "Marca", "Modelo", "Costo", "P. venta", "Stock"},
                new Object[]{"Módulo", "Samsung", "A14", "$ 48,500", "92000 pesos", "3 u."},
                new Object[]{"Módulo", "Samsung", "A15", "consultar"},
                new Object[]{"Módulo Samsung A16", "Samsung", "A16", 1000, 3000, "sin stock"},
                new Object[]{"Módulo", "Motorola", "G32", "US$ 20", 9000, 1},
                new Object[]{"Módulo", "Motorola", "G54", 1000, "USD 20", 1},
                new Object[]{"Módulo", "Motorola", "E22", "1500/1800", 9000, 1},
                new Object[]{"-----", "***", "#N/A"},
                new Object[]{"#REF!", "LG", "K40", 5},
                new Object[]{"TOTAL", null, null, 4820000, 9100000, 512},
                new Object[]{"Subtotal módulos:", null, null, 300});
        Map<String, Object> opciones = columnas("costo", 3, "precio", 4, "stock", 5, "codigo", null, "categoria", null,
                "sumarAlNombre", List.of(1, 2));
        JsonNode r = ok(enviar(t, "/revision", archivo, opciones));
        assertThat(r.get("filas").findValuesAsText("estado")).containsExactly("NUEVO", "PROBLEMA", "NUEVO", "PROBLEMA",
                "PROBLEMA", "PROBLEMA", "PROBLEMA", "PROBLEMA", "PROBLEMA", "PROBLEMA");
        List<String> motivos = r.get("filas").findValuesAsText("motivo");
        assertThat(motivos.get(3)).isEqualTo("El costo está en dólares (US$ 20) y elegiste pesos.");
        assertThat(motivos.get(4)).isEqualTo("El precio de venta está en dólares (USD 20) y va en pesos.");
        assertThat(motivos.get(8)).contains("total");
        assertThat(ok(enviar(t, "", archivo, opciones)).get("nuevos").asInt()).isEqualTo(2);
        JsonNode a14 = articulo(t, "A14");
        assertThat(a14.get("nombre").asText()).isEqualTo("Módulo Samsung A14");
        assertThat(a14.get("costo").decimalValue()).isEqualByComparingTo("48500");
        assertThat(a14.get("precio").decimalValue()).isEqualByComparingTo("92000");
        assertThat(a14.get("stock").asInt()).isEqualTo(3);
        assertThat(articulo(t, "A16").get("nombre").asText()).isEqualTo("Módulo Samsung A16");
        assertThat(ok(enviar(t, "", archivo, opciones)).get("iguales").asInt()).isEqualTo(2);
    }

    @Test
    void onePriceAnswerCoversTheWholeFile() throws Exception {
        String t = taller();
        crear(t, Map.of("nombre", "Cable", "precio", 2000, "costo", 1000, "stock", 7));
        crear(t, Map.of("nombre", "Vidrio", "precio", 900, "costo", 500, "stock", 1));
        crear(t, Map.of("nombre", "Funda", "precio", 6000, "costo", 2500, "stock", 1));
        ok(enviar(t, "", Excel.con(TITULOS, new Object[]{"Cable", 2000, null, 3500}, new Object[]{"Vidrio", 1000},
                        new Object[]{"Funda", 3000}),
                columnas("cambiarPrecio", true)));
        assertThat(articulo(t, "Cable").get("precio").decimalValue()).isEqualByComparingTo("3500"); // the one in the file
        assertThat(articulo(t, "Vidrio").get("precio").decimalValue()).isEqualByComparingTo("1400"); // the suggested one
        assertThat(articulo(t, "Funda").get("costo").decimalValue()).isEqualByComparingTo("3000");
        assertThat(articulo(t, "Funda").get("precio").decimalValue()).isEqualByComparingTo("6000"); // 4200 would lower it
    }

    @Test
    void theRowsTakenOutAreNotStored() throws Exception {
        String t = taller();
        JsonNode r = ok(enviar(t, "", Excel.con(TITULOS, new Object[]{"FUNDAS"}, new Object[]{"Funda", 1500}),
                columnas("omitir", List.of(2))));
        assertThat(r.get("nuevos").asInt()).isEqualTo(1);
        assertThat(r.get("omitidos").asInt()).isEqualTo(1);
        assertThat(node(authGet("/api/inventario", t)).get("content")).hasSize(1);
    }

    @Test
    void aFileInDollarsKeepsTheCostInDollars() throws Exception {
        String t = taller();
        crear(t, Map.of("nombre", "Cable", "precio", 2000, "costo", 1000, "stock", 7));
        ok(enviar(t, "", Excel.con(TITULOS, new Object[]{"Funda", 4}, new Object[]{"Cable", 2}, new Object[]{"Caro", 150000}),
                columnas("moneda", "USD")));
        JsonNode funda = articulo(t, "Funda");
        assertThat(funda.get("costoUsd").decimalValue()).isEqualByComparingTo("4");
        assertThat(funda.get("precio").decimalValue()).isEqualByComparingTo("8400");
        assertThat(articulo(t, "Cable").get("costoUsd").decimalValue()).isEqualByComparingTo("2");
        assertThat(node(authGet("/api/inventario?q=Caro", t)).get("content")).isEmpty(); // surely pesos
    }

    @Test
    void theCodeFindsTheArticleEvenWithAnotherNameAndDoubtsAreNotResolvedAlone() throws Exception {
        String t = taller();
        crear(t, Map.of("nombre", "Cable viejo", "precio", 2000, "costo", 1000, "stock", 1, "sku", "c-1"));
        crear(t, Map.of("nombre", "Doble", "precio", 1, "stock", 1));
        crear(t, Map.of("nombre", "doble", "precio", 1, "stock", 1));
        long archivado = crear(t, Map.of("nombre", "Guardado", "precio", 1, "stock", 1));
        authPost("/api/inventario/" + archivado + "/archivo", t).andExpect(status().isOk());
        JsonNode r = ok(enviar(t, "/revision", Excel.con(TITULOS, new Object[]{"Cable USB-C", 1100, null, null, "C-1"},
                new Object[]{"Doble", 5}, new Object[]{"Guardado", 5}), columnas()));
        assertThat(r.get("filas").findValuesAsText("estado")).containsExactly("CAMBIA", "PROBLEMA", "PROBLEMA");
        assertThat(r.at("/filas/1/motivo").asText()).contains("más de uno");
        assertThat(r.at("/filas/2/motivo").asText()).contains("archivado");
    }

    @Test
    void onlyAnAdminWithProCanUseItAndEachWorkshopSeesItsOwn() throws Exception {
        String u = UUID.randomUUID().toString();
        String gratis = registrar("Gratis " + u, "gratis-" + u + "@test.com");
        configurarSuscripcion(gratis, PlanType.FREE, EstadoSuscripcion.ACTIVA);
        byte[] archivo = Excel.con(TITULOS, new Object[]{"Cable", 1200});
        enviar(gratis, "/lectura", archivo, null).andExpect(status().isPaymentRequired());

        String uno = taller();
        String otro = taller();
        String email = "carga-" + u + "@test.com";
        authPost("/api/usuarios", uno, json(Map.of("username", "Carga", "email", email, "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail(email);
        String empleado = login(email, "secret123");
        enviar(empleado, "/lectura", archivo, null).andExpect(status().isForbidden());
        enviar(empleado, "", archivo, columnas()).andExpect(status().isForbidden());
        crear(uno, Map.of("nombre", "Cable", "precio", 2000, "costo", 1000, "stock", 7));
        ok(enviar(otro, "", archivo, columnas()));
        assertThat(articulo(uno, "Cable").get("costo").decimalValue()).isEqualByComparingTo("1000");
        mvc.perform(multipart(URL).file(new MockMultipartFile("file", archivo))).andExpect(status().is4xxClientError());
    }

    @Test
    void confirmingTwiceAtTheSameTimeDoesNotDuplicate() throws Exception {
        String t = taller();
        byte[] archivo = Excel.con(TITULOS, new Object[]{"Funda", 1500, 3}, new Object[]{"Cable", 900, 5});
        try (var hilos = Executors.newFixedThreadPool(2)) {
            var salida = new CountDownLatch(1);
            List<Future<Integer>> pedidos = Stream.of(1, 2).map(i -> hilos.submit(() -> {
                salida.await();
                return ok(enviar(t, "", archivo, columnas())).get("nuevos").asInt();
            })).toList();
            salida.countDown();
            assertThat(pedidos.get(0).get(30, TimeUnit.SECONDS) + pedidos.get(1).get(30, TimeUnit.SECONDS)).isEqualTo(2);
        }
        assertThat(node(authGet("/api/inventario", t)).get("content")).hasSize(2);
        assertThat(articulo(t, "Funda").get("stock").asInt()).isEqualTo(3);
    }

    @Test
    void wrongOptionsAndFilesAreExplained() throws Exception {
        String t = taller();
        byte[] archivo = Excel.con(TITULOS, new Object[]{"Cable", 1200});
        enviar(t, "/revision", archivo, columnas("nombre", null)).andExpect(status().isBadRequest());
        enviar(t, "/revision", archivo, columnas("costo", 0)).andExpect(status().isBadRequest()); // one column, two uses
        enviar(t, "/revision", archivo, columnas("costo", 700)).andExpect(status().isBadRequest());
        assertThat(node(enviar(t, "/lectura", "hola".getBytes(), null).andExpect(status().isBadRequest())).get("code").asText())
                .isEqualTo("EXCEL_FORMATO");
    }
}
