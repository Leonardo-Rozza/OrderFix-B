package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** P1 completo: una orden cerrada no admite repuestos ni presupuestos nuevos o modificados; las lecturas siguen. */
class OrdenCerradaRepuestosPresupuestosTests extends IntegrationTestBase {

    private static final Map<String, Object> ITEMS = Map.of(
            "items", List.of(Map.of("descripcion", "Modulo", "cantidad", 1, "precioUnitario", 9000)));

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    /** ABANDONADO no se alcanza desde cualquier estado por la API; el cierre se fija directo para aislar la regla. */
    private void cerrar(long orden, String cierre) {
        jdbc.update("UPDATE reparaciones SET estado=? WHERE id=?", cierre, orden);
    }

    private long orden(String t, String tel) throws Exception {
        return node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", tel, "equipoMarca", "M", "equipoModelo", "X",
                "descripcionProblema", "z"))).andExpect(status().isCreated())).at("/reparacion/id").asLong();
    }

    private long articulo(String t, String sku, int stock) throws Exception {
        return idOf(authPost("/api/inventario", t, json(Map.of(
                "nombre", "Pieza " + sku, "sku", sku, "precio", 1000, "stock", stock, "stockMinimo", 0)))
                .andExpect(status().isCreated()));
    }

    private int stock(String t, long articulo) throws Exception {
        return node(authGet("/api/inventario/" + articulo, t).andExpect(status().isOk())).get("stock").asInt();
    }

    private long repuesto(String t, long orden, Long articulo, int cantidad) throws Exception {
        Map<String, Object> body = new java.util.HashMap<>(Map.of(
                "nombre", "Repuesto", "precio", 1000, "reparacionId", orden, "cantidad", cantidad));
        if (articulo != null) body.put("articuloId", articulo);
        return idOf(authPost("/api/repuestos", t, json(body)).andExpect(status().isCreated()));
    }

    private void assertCerrada(org.springframework.test.web.servlet.ResultActions r) throws Exception {
        assertThat(node(r.andExpect(status().isConflict())).get("code").asText()).isEqualTo("REPARACION_CERRADA");
    }

    private BigDecimalHolder total(String t, long orden) throws Exception {
        return new BigDecimalHolder(node(authGet("/api/reparaciones/" + orden, t).andExpect(status().isOk())).get("total").decimalValue());
    }

    private record BigDecimalHolder(java.math.BigDecimal value) { }

    @ParameterizedTest
    @ValueSource(strings = {"CANCELADO", "ABANDONADO"})
    void losRepuestosDeUnaOrdenCerradaQuedanCongelados(String cierre) throws Exception {
        String t = registrar("Taller Cerr Rep " + cierre, "cerr-rep-" + cierre.toLowerCase() + "@test.com");
        activarPro(t);
        long orden = orden(t, "1155500" + (cierre.equals("CANCELADO") ? "201" : "202"));
        long otra = orden(t, "1155500" + (cierre.equals("CANCELADO") ? "203" : "204"));
        long art = articulo(t, "S-" + cierre, 10);
        long repuesto = repuesto(t, orden, art, 3);
        long libre = repuesto(t, otra, art, 1);
        assertThat(stock(t, art)).isEqualTo(6);
        cerrar(orden, cierre);
        // Se mide ya cerrada: al cancelar el total pasa a ser solo el cargo por revisión (sin repuestos).
        var antes = total(t, orden);

        // Alta, edición, reasignación (desde y hacia la orden cerrada) y baja: todo 409 y sin tocar el stock.
        assertCerrada(authPost("/api/repuestos", t, json(Map.of("nombre", "Nuevo", "precio", 5000,
                "reparacionId", orden, "articuloId", art, "cantidad", 2))));
        assertCerrada(authPut("/api/repuestos/" + repuesto, t, json(Map.of("nombre", "Editado", "precio", 9000,
                "reparacionId", orden, "articuloId", art, "cantidad", 5))));
        assertCerrada(authPut("/api/repuestos/" + repuesto, t, json(Map.of("nombre", "Repuesto", "precio", 1000,
                "reparacionId", otra, "articuloId", art, "cantidad", 3))));
        assertCerrada(authPut("/api/repuestos/" + libre, t, json(Map.of("nombre", "Repuesto", "precio", 1000,
                "reparacionId", orden, "articuloId", art, "cantidad", 1))));
        assertCerrada(authDelete("/api/repuestos/" + repuesto, t));

        assertThat(stock(t, art)).isEqualTo(6);
        assertThat(total(t, orden)).isEqualTo(antes);
        // Las lecturas siguen permitidas y lo cargado antes del cierre se conserva.
        assertThat(node(authGet("/api/repuestos/" + repuesto, t).andExpect(status().isOk())).get("cantidad").asInt()).isEqualTo(3);
        assertThat(node(authGet("/api/repuestos/reparacion/" + orden, t).andExpect(status().isOk())).size()).isEqualTo(1);
    }

    @Test
    void unaOrdenEntregadaNoAdmiteMasRepuestos() throws Exception {
        String t = registrar("Taller Entregada Rep", "entregada-rep@test.com");
        long orden = orden(t, "1155500205");
        authPatch("/api/reparaciones/" + orden + "/estado", t, json(Map.of("estado", "EN_PROCESO"))).andExpect(status().isOk());
        authPatch("/api/reparaciones/" + orden + "/estado", t, json(Map.of("estado", "COMPLETADO"))).andExpect(status().isOk());
        authPatch("/api/reparaciones/" + orden + "/estado", t, json(Map.of("estado", "ENTREGADO", "precioFinal", 15000)))
                .andExpect(status().isOk());

        assertCerrada(authPost("/api/repuestos", t, json(Map.of("nombre", "Tardío", "precio", 5000, "reparacionId", orden))));
        assertThat(total(t, orden).value()).isEqualByComparingTo("15000");
    }

    @Test
    void losRepuestosSueltosYLasOrdenesAbiertasSiguenFuncionando() throws Exception {
        String t = registrar("Taller Rep Abiertos", "rep-abiertos@test.com");
        activarPro(t);
        long orden = orden(t, "1155500206");
        long art = articulo(t, "S-OPEN", 10);
        long suelto = idOf(authPost("/api/repuestos", t, json(Map.of("nombre", "Suelto", "precio", 100)))
                .andExpect(status().isCreated()));

        long repuesto = repuesto(t, orden, art, 2);
        authPut("/api/repuestos/" + suelto, t, json(Map.of("nombre", "Suelto", "precio", 100, "reparacionId", orden)))
                .andExpect(status().isOk());
        authDelete("/api/repuestos/" + repuesto, t).andExpect(status().isNoContent());
        assertThat(stock(t, art)).isEqualTo(10);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CANCELADO", "ABANDONADO"})
    void lospresupuestosDeUnaOrdenCerradaQuedanCongelados(String cierre) throws Exception {
        String t = registrar("Taller Cerr Pres " + cierre, "cerr-pres-" + cierre.toLowerCase() + "@test.com");
        long orden = orden(t, "1155500" + (cierre.equals("CANCELADO") ? "211" : "212"));
        String base = "/api/reparaciones/" + orden + "/presupuestos";
        long pendiente = idOf(authPost(base, t, json(ITEMS)).andExpect(status().isCreated()));
        cerrar(orden, cierre);

        assertCerrada(authPost(base, t, json(ITEMS)));
        assertCerrada(authPost(base + "/" + pendiente + "/aprobar", t, "{}"));
        assertCerrada(authPost(base + "/" + pendiente + "/rechazar", t, "{}"));
        assertCerrada(authPost(base + "/" + pendiente + "/represupuestar", t, json(ITEMS)));

        JsonNode lista = node(authGet(base, t).andExpect(status().isOk()));
        assertThat(lista.size()).isEqualTo(1);
        assertThat(lista.get(0).get("estado").asText()).isEqualTo("PENDIENTE");
        assertThat(node(authGet("/api/reparaciones/" + orden, t).andExpect(status().isOk())).get("estado").asText()).isEqualTo(cierre);
    }

    @Test
    void elClienteNoPuedeResponderUnPresupuestoDeUnaOrdenCerradaDesdeElSeguimiento() throws Exception {
        String t = registrar("Taller Pres Publico", "pres-publico@test.com");
        JsonNode ir = node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "1155500213", "equipoMarca", "M", "equipoModelo", "X",
                "descripcionProblema", "z"))).andExpect(status().isCreated()));
        long orden = ir.at("/reparacion/id").asLong();
        String codigo = ir.at("/reparacion/codigoSeguimiento").asText();
        long pendiente = idOf(authPost("/api/reparaciones/" + orden + "/presupuestos", t, json(ITEMS)).andExpect(status().isCreated()));
        authPatch("/api/reparaciones/" + orden + "/estado", t, json(Map.of("estado", "CANCELADO", "precioFinal", 0))).andExpect(status().isOk());

        var r = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/seguimiento/" + codigo + "/presupuesto/aprobar")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content(json(Map.of("presupuestoId", pendiente))));
        assertCerrada(r);
        assertThat(node(authGet("/api/reparaciones/" + orden, t).andExpect(status().isOk())).get("estado").asText()).isEqualTo("CANCELADO");
    }

    @Test
    void lasOrdenesAbiertasSiguenAdmitiendoPresupuestos() throws Exception {
        String t = registrar("Taller Pres Abierta", "pres-abierta@test.com");
        long orden = orden(t, "1155500214");
        String base = "/api/reparaciones/" + orden + "/presupuestos";
        long id = idOf(authPost(base, t, json(ITEMS)).andExpect(status().isCreated()));
        authPost(base + "/" + id + "/aprobar", t, "{}").andExpect(status().isOk());
    }
}
