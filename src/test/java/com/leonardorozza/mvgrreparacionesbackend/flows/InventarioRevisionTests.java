package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Inventory review fixes: plan gate on parts, bounds, minimum, low stock, in-use flag, search. */
class InventarioRevisionTests extends IntegrationTestBase {

    private long articulo(String t, String nombre, int stock, Integer minimo) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("nombre", nombre);
        body.put("precio", 100);
        body.put("stock", stock);
        if (minimo != null) {
            body.put("stockMinimo", minimo);
        }
        return idOf(authPost("/api/inventario", t, json(body)).andExpect(status().isCreated()));
    }

    private long orden(String t, String telefono) throws Exception {
        return node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", telefono,
                "equipoMarca", "M", "equipoModelo", "X", "descripcionProblema", "z")))
                .andExpect(status().isCreated())).get("reparacion").get("id").asLong();
    }

    private int stockDe(String t, long articuloId) throws Exception {
        return node(authGet("/api/inventario/" + articuloId, t).andExpect(status().isOk()))
                .get("stock").asInt();
    }

    // ---------- I2: plan gate on parts that move stock ----------

    @Test
    void repuestoQueMueveStockExigeInventarioPeroElRestoSigueLibre() throws Exception {
        String t = registrar("Taller Gate", "gate-rep-" + UUID.randomUUID() + "@test.com");
        activarPro(t);
        long a1 = articulo(t, "Pantalla", 10, 0);
        long a2 = articulo(t, "Bateria", 10, 0);
        long ord = orden(t, "117101");
        long vinculado = idOf(authPost("/api/repuestos", t, json(Map.of(
                "nombre", "Pantalla", "precio", 100, "reparacionId", ord,
                "articuloId", a1, "cantidad", 2))).andExpect(status().isCreated()));
        assertThat(stockDe(t, a1)).isEqualTo(8);

        configurarSuscripcion(t, PlanType.FREE, EstadoSuscripcion.ACTIVA);

        // Moves stock: blocked.
        authPost("/api/repuestos", t, json(Map.of(
                "nombre", "Pantalla", "precio", 100, "reparacionId", ord,
                "articuloId", a1, "cantidad", 1))).andExpect(status().is(402));
        authPut("/api/repuestos/" + vinculado, t, json(Map.of(
                "nombre", "Pantalla", "precio", 100, "reparacionId", ord,
                "articuloId", a1, "cantidad", 5))).andExpect(status().is(402));
        authPut("/api/repuestos/" + vinculado, t, json(Map.of(
                "nombre", "Bateria", "precio", 100, "reparacionId", ord,
                "articuloId", a2, "cantidad", 2))).andExpect(status().is(402));

        // Does not move stock: allowed.
        authPost("/api/repuestos", t, json(Map.of(
                "nombre", "Cinta", "precio", 50, "reparacionId", ord)))
                .andExpect(status().isCreated());
        authPut("/api/repuestos/" + vinculado, t, json(Map.of(
                "nombre", "Pantalla OLED", "precio", 150, "reparacionId", ord,
                "descripcion", "nota")))
                .andExpect(status().isOk());
        authPut("/api/repuestos/" + vinculado, t, json(Map.of(
                "nombre", "Pantalla OLED", "precio", 150, "reparacionId", ord,
                "articuloId", a1, "cantidad", 2)))
                .andExpect(status().isOk());
        authDelete("/api/repuestos/" + vinculado, t).andExpect(status().isNoContent());

        activarPro(t);
        assertThat(stockDe(t, a1)).isEqualTo(10);
        assertThat(stockDe(t, a2)).isEqualTo(10);
    }

    // ---------- I3: part name length ----------

    @Test
    void nombreDeRepuestoAdmite120YRechazaMasConErrorDeCampo() throws Exception {
        String t = registrar("Taller Nombre", "nombre-rep-" + UUID.randomUUID() + "@test.com");
        activarPro(t);
        long ord = orden(t, "117102");

        authPost("/api/repuestos", t, json(Map.of(
                "nombre", "n".repeat(120), "precio", 10, "reparacionId", ord)))
                .andExpect(status().isCreated());

        JsonNode error = node(authPost("/api/repuestos", t, json(Map.of(
                "nombre", "n".repeat(121), "precio", 10, "reparacionId", ord)))
                .andExpect(status().isBadRequest()));
        assertThat(error.at("/code").asText()).isEqualTo("VALIDACION_FALLIDA");
        assertThat(error.at("/details/campos").has("nombre")).isTrue();
    }

    @Test
    void descripcionDeRepuestoRechazaMasDe255ConErrorDeCampo() throws Exception {
        String t = registrar("Taller Desc", "desc-rep-" + UUID.randomUUID() + "@test.com");
        activarPro(t);
        JsonNode error = node(authPost("/api/repuestos", t, json(Map.of(
                "nombre", "x", "precio", 10, "descripcion", "d".repeat(256))))
                .andExpect(status().isBadRequest()));
        assertThat(error.at("/details/campos").has("descripcion")).isTrue();
    }

    // ---------- I7: clearing the minimum ----------

    @Test
    void actualizarSinStockMinimoLoDejaEnCero() throws Exception {
        String t = registrar("Taller Min", "min-" + UUID.randomUUID() + "@test.com");
        activarPro(t);
        long id = articulo(t, "Flex", 3, 5);

        JsonNode actualizado = node(authPut("/api/inventario/" + id, t, json(Map.of(
                "nombre", "Flex", "precio", 100))).andExpect(status().isOk()));
        assertThat(actualizado.get("stockMinimo").asInt()).isZero();
        assertThat(actualizado.get("stockBajo").asBoolean()).isFalse();
    }

    // ---------- I8: low stock only when a minimum is set ----------

    @Test
    void sinMinimoNoHayStockBajoNiEnListaNiEnEndpointNiEnDashboard() throws Exception {
        String t = registrar("Taller Bajo", "bajo-" + UUID.randomUUID() + "@test.com");
        activarPro(t);
        articulo(t, "Sin minimo", 0, 0);
        articulo(t, "En el limite", 5, 5);
        articulo(t, "Holgado", 9, 5);

        JsonNode lista = node(authGet("/api/inventario?size=50", t).andExpect(status().isOk()))
                .get("content");
        Map<String, Boolean> bajoPorNombre = new LinkedHashMap<>();
        lista.forEach(n -> bajoPorNombre.put(n.get("nombre").asText(), n.get("stockBajo").asBoolean()));
        assertThat(bajoPorNombre).containsEntry("Sin minimo", false)
                .containsEntry("En el limite", true)
                .containsEntry("Holgado", false);

        JsonNode bajo = node(authGet("/api/inventario/stock-bajo", t).andExpect(status().isOk()));
        assertThat(bajo.size()).isEqualTo(1);
        assertThat(bajo.get(0).get("nombre").asText()).isEqualTo("En el limite");

        assertThat(node(authGet("/api/dashboard", t).andExpect(status().isOk()))
                .get("articulosStockBajo").asInt()).isEqualTo(1);
    }

    // ---------- Zero adjustment ----------

    @Test
    void ajusteConDeltaCeroEsErrorDeCampo() throws Exception {
        String t = registrar("Taller Cero", "cero-" + UUID.randomUUID() + "@test.com");
        activarPro(t);
        long id = articulo(t, "Pin", 4, 0);

        JsonNode error = node(authPost("/api/inventario/" + id + "/ajuste", t,
                json(Map.of("delta", 0, "motivo", "nada"))).andExpect(status().isBadRequest()));
        assertThat(error.at("/code").asText()).isEqualTo("VALIDACION_FALLIDA");
        assertThat(error.at("/details/campos/delta").asText()).isEqualTo("El ajuste no puede ser 0.");
        assertThat(stockDe(t, id)).isEqualTo(4);
    }

    // ---------- In-use flag ----------

    @Test
    void articuloExponeEnUsoEnListaYEnDetalle() throws Exception {
        String t = registrar("Taller Uso", "uso-" + UUID.randomUUID() + "@test.com");
        activarPro(t);
        long usado = articulo(t, "Usado", 5, 0);
        long libre = articulo(t, "Libre", 5, 0);
        long ord = orden(t, "117103");
        authPost("/api/repuestos", t, json(Map.of(
                "nombre", "Usado", "precio", 10, "reparacionId", ord,
                "articuloId", usado, "cantidad", 1))).andExpect(status().isCreated());

        assertThat(node(authGet("/api/inventario/" + usado, t)).get("enUso").asBoolean()).isTrue();
        assertThat(node(authGet("/api/inventario/" + libre, t)).get("enUso").asBoolean()).isFalse();

        Map<String, Boolean> porNombre = new LinkedHashMap<>();
        node(authGet("/api/inventario?size=50", t)).get("content")
                .forEach(n -> porNombre.put(n.get("nombre").asText(), n.get("enUso").asBoolean()));
        assertThat(porNombre).containsEntry("Usado", true).containsEntry("Libre", false);

        node(authGet("/api/inventario/stock-bajo", t)); // shape stays valid for the other endpoint
        authDelete("/api/inventario/" + usado, t).andExpect(status().isConflict());
    }

    // ---------- Search wildcards ----------

    @Test
    void busquedaTrataPorcentajeYGuionBajoComoTextoLiteral() throws Exception {
        String t = registrar("Taller Busca", "busca-" + UUID.randomUUID() + "@test.com");
        activarPro(t);
        articulo(t, "Cable_USB", 1, 0);
        articulo(t, "CableXUSB", 1, 0);
        articulo(t, "Tapa 100% nueva", 1, 0);
        articulo(t, "Tapa 1000 nueva", 1, 0);

        JsonNode guion = node(authGet("/api/inventario?q=Cable_", t).andExpect(status().isOk()))
                .get("content");
        assertThat(guion.size()).isEqualTo(1);
        assertThat(guion.get(0).get("nombre").asText()).isEqualTo("Cable_USB");

        JsonNode pct = node(authGet("/api/inventario?q=100%", t).andExpect(status().isOk()))
                .get("content");
        assertThat(pct.size()).isEqualTo(1);
        assertThat(pct.get(0).get("nombre").asText()).isEqualTo("Tapa 100% nueva");

        // Case and accents still match.
        articulo(t, "Batería", 1, 0);
        assertThat(node(authGet("/api/inventario?q=bateria", t)).get("content").size()).isEqualTo(1);
    }
}
