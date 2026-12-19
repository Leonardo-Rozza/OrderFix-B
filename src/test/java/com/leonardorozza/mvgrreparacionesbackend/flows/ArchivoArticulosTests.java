package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Decision D3: articles can be archived and reactivated; an archived article cannot be linked to a part. */
class ArchivoArticulosTests extends IntegrationTestBase {

    private long articulo(String t, String nombre, int stock, int minimo) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("nombre", nombre);
        body.put("precio", 100);
        body.put("stock", stock);
        body.put("stockMinimo", minimo);
        return idOf(authPost("/api/inventario", t, json(body)).andExpect(status().isCreated()));
    }

    private long orden(String t, String telefono) throws Exception {
        return node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", telefono,
                "equipoMarca", "M", "equipoModelo", "X", "descripcionProblema", "z")))
                .andExpect(status().isCreated())).get("reparacion").get("id").asLong();
    }

    private long repuesto(String t, long ord, long art, int cantidad) throws Exception {
        return idOf(authPost("/api/repuestos", t, json(Map.of(
                "nombre", "Pieza", "precio", 100, "reparacionId", ord,
                "articuloId", art, "cantidad", cantidad))).andExpect(status().isCreated()));
    }

    private JsonNode articuloJson(String t, long id) throws Exception {
        return node(authGet("/api/inventario/" + id, t).andExpect(status().isOk()));
    }

    private int movimientos(String t, long id) throws Exception {
        return node(authGet("/api/inventario/" + id + "/movimientos?size=100", t).andExpect(status().isOk()))
                .get("content").size();
    }

    private List<String> nombres(JsonNode page) {
        List<String> out = new ArrayList<>();
        page.get("content").forEach(n -> out.add(n.get("nombre").asText()));
        return out;
    }

    private String proTaller(String nombre) throws Exception {
        String t = registrar(nombre, "arch-" + UUID.randomUUID() + "@test.com");
        activarPro(t);
        return t;
    }

    @Test
    void archivarYReactivarEsIdempotenteYDevuelveElArticulo() throws Exception {
        String t = proTaller("Taller Archivo");
        long a = articulo(t, "Pantalla", 5, 0);

        JsonNode archivado = node(authPost("/api/inventario/" + a + "/archivo", t).andExpect(status().isOk()));
        assertThat(archivado.get("id").asLong()).isEqualTo(a);
        assertThat(archivado.get("activo").asBoolean()).isFalse();
        // Idempotent.
        assertThat(node(authPost("/api/inventario/" + a + "/archivo", t).andExpect(status().isOk()))
                .get("activo").asBoolean()).isFalse();
        assertThat(articuloJson(t, a).get("activo").asBoolean()).isFalse();

        JsonNode activo = node(authDelete("/api/inventario/" + a + "/archivo", t).andExpect(status().isOk()));
        assertThat(activo.get("activo").asBoolean()).isTrue();
        assertThat(node(authDelete("/api/inventario/" + a + "/archivo", t).andExpect(status().isOk()))
                .get("activo").asBoolean()).isTrue();
    }

    @Test
    void soloAdminArchivaYElPlanGratisYOtroTallerNoPueden() throws Exception {
        String t = proTaller("Taller Permisos");
        long a = articulo(t, "Bateria", 5, 0);

        String emailEmp = "arch-emp-" + UUID.randomUUID() + "@test.com";
        authPost("/api/usuarios", t, json(Map.of(
                "username", "Emp", "email", emailEmp, "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail(emailEmp);
        String empleado = login(emailEmp, "secret123");
        authPost("/api/inventario/" + a + "/archivo", empleado).andExpect(status().isForbidden());
        authDelete("/api/inventario/" + a + "/archivo", empleado).andExpect(status().isForbidden());

        String otro = proTaller("Taller Otro");
        authPost("/api/inventario/" + a + "/archivo", otro).andExpect(status().isNotFound());
        authDelete("/api/inventario/" + a + "/archivo", otro).andExpect(status().isNotFound());

        configurarSuscripcion(t, PlanType.FREE, EstadoSuscripcion.ACTIVA);
        authPost("/api/inventario/" + a + "/archivo", t).andExpect(status().is(402));
        authDelete("/api/inventario/" + a + "/archivo", t).andExpect(status().is(402));
        activarPro(t);
        assertThat(articuloJson(t, a).get("activo").asBoolean()).isTrue();
    }

    @Test
    void elListadoOcultaArchivadosYElFiltroLosMuestraConBusquedaYPaginado() throws Exception {
        String t = proTaller("Taller Lista");
        long viejo = articulo(t, "Pantalla vieja", 1, 0);
        long viejo2 = articulo(t, "Pantalla rota", 1, 0);
        articulo(t, "Pantalla nueva", 1, 0);
        articulo(t, "Cargador", 1, 0);
        authPost("/api/inventario/" + viejo + "/archivo", t).andExpect(status().isOk());
        authPost("/api/inventario/" + viejo2 + "/archivo", t).andExpect(status().isOk());

        assertThat(nombres(node(authGet("/api/inventario", t).andExpect(status().isOk()))))
                .containsExactly("Cargador", "Pantalla nueva");
        assertThat(nombres(node(authGet("/api/inventario?q=pantalla", t).andExpect(status().isOk()))))
                .containsExactly("Pantalla nueva");

        JsonNode archivados = node(authGet("/api/inventario?archivados=true", t).andExpect(status().isOk()));
        assertThat(nombres(archivados)).containsExactly("Pantalla rota", "Pantalla vieja");
        assertThat(archivados.get("content").get(0).get("activo").asBoolean()).isFalse();
        assertThat(nombres(node(authGet("/api/inventario?archivados=true&q=vieja", t).andExpect(status().isOk()))))
                .containsExactly("Pantalla vieja");
        JsonNode pagina = node(authGet("/api/inventario?archivados=true&size=1&page=1", t).andExpect(status().isOk()));
        assertThat(nombres(pagina)).containsExactly("Pantalla vieja");
        assertThat(pagina.at("/page/totalElements").asInt()).isEqualTo(2);

        authDelete("/api/inventario/" + viejo + "/archivo", t).andExpect(status().isOk());
        assertThat(nombres(node(authGet("/api/inventario?q=pantalla", t).andExpect(status().isOk()))))
                .containsExactly("Pantalla nueva", "Pantalla vieja");
    }

    @Test
    void stockBajoYDashboardIgnoranArchivados() throws Exception {
        String t = proTaller("Taller Bajo");
        long a = articulo(t, "Bajo archivado", 1, 5);
        articulo(t, "Bajo activo", 1, 5);
        assertThat(node(authGet("/api/dashboard", t).andExpect(status().isOk()))
                .get("articulosStockBajo").asInt()).isEqualTo(2);

        authPost("/api/inventario/" + a + "/archivo", t).andExpect(status().isOk());

        JsonNode bajo = node(authGet("/api/inventario/stock-bajo", t).andExpect(status().isOk()));
        assertThat(bajo.size()).isEqualTo(1);
        assertThat(bajo.get(0).get("nombre").asText()).isEqualTo("Bajo activo");
        assertThat(node(authGet("/api/dashboard", t).andExpect(status().isOk()))
                .get("articulosStockBajo").asInt()).isEqualTo(1);
    }

    @Test
    void vincularUnArticuloArchivadoSeRechazaSinCambiarNada() throws Exception {
        String t = proTaller("Taller Vinculo");
        long archivado = articulo(t, "Archivado", 10, 0);
        long activo = articulo(t, "Activo", 10, 0);
        long ord = orden(t, "118001");
        long parte = repuesto(t, ord, activo, 2);
        authPost("/api/inventario/" + archivado + "/archivo", t).andExpect(status().isOk());
        int movs = movimientos(t, archivado);

        JsonNode crear = node(authPost("/api/repuestos", t, json(Map.of(
                "nombre", "Pieza", "precio", 100, "reparacionId", ord,
                "articuloId", archivado, "cantidad", 3))).andExpect(status().isConflict()));
        assertThat(crear.get("code").asText()).isEqualTo("ARTICULO_ARCHIVADO");
        assertThat(crear.get("message").asText()).isEqualTo(
                "El artículo está archivado. Reactivalo para usarlo en una reparación.");

        JsonNode relinkear = node(authPut("/api/repuestos/" + parte, t, json(Map.of(
                "nombre", "Pieza", "precio", 100, "reparacionId", ord,
                "articuloId", archivado, "cantidad", 2))).andExpect(status().isConflict()));
        assertThat(relinkear.get("code").asText()).isEqualTo("ARTICULO_ARCHIVADO");

        assertThat(articuloJson(t, archivado).get("stock").asInt()).isEqualTo(10);
        assertThat(articuloJson(t, activo).get("stock").asInt()).isEqualTo(8);
        assertThat(movimientos(t, archivado)).isEqualTo(movs);
        assertThat(node(authGet("/api/repuestos/" + parte, t).andExpect(status().isOk()))
                .get("articuloId").asLong()).isEqualTo(activo);

        // Reactivated: it links again.
        authDelete("/api/inventario/" + archivado + "/archivo", t).andExpect(status().isOk());
        repuesto(t, ord, archivado, 3);
        assertThat(articuloJson(t, archivado).get("stock").asInt()).isEqualTo(7);
    }

    @Test
    void unaParteQueYaApuntaAUnArchivadoSigueFuncionandoYDevuelveStockAlCancelar() throws Exception {
        String t = proTaller("Taller Parte");
        long a = articulo(t, "Pantalla", 10, 0);
        long ord = orden(t, "118002");
        long parte = repuesto(t, ord, a, 2);
        long otraParte = repuesto(t, ord, a, 1);
        authPost("/api/inventario/" + a + "/archivo", t).andExpect(status().isOk());
        assertThat(articuloJson(t, a).get("stock").asInt()).isEqualTo(7);
        int movs = movimientos(t, a);

        // Name/price edit keeping the same article, and quantity change.
        authPut("/api/repuestos/" + parte, t, json(Map.of(
                "nombre", "Pantalla OLED", "precio", 150, "reparacionId", ord,
                "articuloId", a, "cantidad", 2))).andExpect(status().isOk());
        authPut("/api/repuestos/" + parte, t, json(Map.of(
                "nombre", "Pantalla OLED", "precio", 150, "reparacionId", ord,
                "articuloId", a, "cantidad", 4))).andExpect(status().isOk());
        assertThat(articuloJson(t, a).get("stock").asInt()).isEqualTo(5);
        // Deleting a part returns its stock.
        authDelete("/api/repuestos/" + otraParte, t).andExpect(status().isNoContent());
        authGet("/api/repuestos/" + otraParte, t).andExpect(status().isNotFound());
        assertThat(articuloJson(t, a).get("stock").asInt()).isEqualTo(6);
        assertThat(movimientos(t, a)).isEqualTo(movs + 2);

        // Cancelling returns what is left.
        authPatch("/api/reparaciones/" + ord + "/estado", t,
                json(Map.of("estado", "CANCELADO", "precioFinal", 0))).andExpect(status().isOk());
        assertThat(articuloJson(t, a).get("stock").asInt()).isEqualTo(10);
        assertThat(movimientos(t, a)).isEqualTo(movs + 3);
        assertThat(articuloJson(t, a).get("activo").asBoolean()).isFalse();
    }

    @Test
    void unArticuloArchivadoSeAjustaSeEditaYSeBorraSiNoSeUso() throws Exception {
        String t = proTaller("Taller Ajuste");
        long a = articulo(t, "Cable", 5, 0);
        authPost("/api/inventario/" + a + "/archivo", t).andExpect(status().isOk());

        JsonNode ajustado = node(authPost("/api/inventario/" + a + "/ajuste", t, json(Map.of(
                "delta", 3, "motivo", "Conteo"))).andExpect(status().isOk()));
        assertThat(ajustado.get("stock").asInt()).isEqualTo(8);
        assertThat(ajustado.get("activo").asBoolean()).isFalse();

        JsonNode editado = node(authPut("/api/inventario/" + a, t, json(Map.of(
                "nombre", "Cable USB", "precio", 120))).andExpect(status().isOk()));
        assertThat(editado.get("nombre").asText()).isEqualTo("Cable USB");
        assertThat(editado.get("activo").asBoolean()).isFalse();

        authDelete("/api/inventario/" + a, t).andExpect(status().isNoContent());
        authGet("/api/inventario/" + a, t).andExpect(status().isNotFound());
    }
}
