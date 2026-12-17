package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Back on the free plan the workshop keeps READING its inventory and cobros history, but every write is a
 * 402 with the stable code FUNCION_PRO (decision D1). The employee limit keeps its own code.
 */
class PlanSoloLecturaTests extends IntegrationTestBase {

    private record Taller(String token, long articulo, long reparacion, long cobro) {}

    /** A PRO workshop with data, then downgraded to FREE (the trial/paid term is over). */
    private Taller tallerConDatosQueVuelveAFree(String nombre) throws Exception {
        String t = registrar(nombre, "lectura-" + UUID.randomUUID() + "@test.com");
        activarPro(t);
        long articulo = idOf(authPost("/api/inventario", t, json(Map.of(
                "nombre", "Pantalla", "precio", 100, "stock", 5, "stockMinimo", 1))).andExpect(status().isCreated()));
        long reparacion = node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "1155" + (100000 + (int) (Math.random() * 800000)),
                "equipoMarca", "M", "equipoModelo", "X", "descripcionProblema", "z")))
                .andExpect(status().isCreated())).at("/reparacion/id").asLong();
        fijarPrecioFinal(t, reparacion, 1000);
        long cobro = idOf(authPost("/api/reparaciones/" + reparacion + "/cobros", t, json(Map.of(
                "monto", 50, "metodo", "EFECTIVO", "operacionId", UUID.randomUUID().toString())))
                .andExpect(status().isCreated()));
        authPut("/api/taller/datos-cobro", t, json(Map.of("alias", "taller.mp", "mostrarEnResumen", true)))
                .andExpect(status().isOk());
        configurarSuscripcion(t, PlanType.FREE, EstadoSuscripcion.ACTIVA);
        return new Taller(t, articulo, reparacion, cobro);
    }

    @Test
    void sinPlanProSeLeeTodoElInventarioYLosCobros() throws Exception {
        Taller w = tallerConDatosQueVuelveAFree("Taller Lectura");

        authGet("/api/inventario", w.token()).andExpect(status().isOk());
        authGet("/api/inventario/" + w.articulo(), w.token()).andExpect(status().isOk());
        authGet("/api/inventario/" + w.articulo() + "/movimientos", w.token()).andExpect(status().isOk());
        authGet("/api/inventario/stock-bajo", w.token()).andExpect(status().isOk());
        JsonNode cobros = node(authGet("/api/reparaciones/" + w.reparacion() + "/cobros", w.token())
                .andExpect(status().isOk()));
        assertThat(cobros.get("cobros")).hasSize(1);
        authGet("/api/caja", w.token()).andExpect(status().isOk());
        authGet("/api/reparaciones/" + w.reparacion() + "/recibo", w.token()).andExpect(status().isOk());
        authGet("/api/reparaciones/" + w.reparacion() + "/resumen-digital", w.token()).andExpect(status().isOk());
        JsonNode datos = node(authGet("/api/taller/datos-cobro", w.token()).andExpect(status().isOk()));
        assertThat(datos.get("alias").asText()).isEqualTo("taller.mp");
    }

    @Test
    void sinPlanProTodaEscrituraDeInventarioEsFuncionPro() throws Exception {
        Taller w = tallerConDatosQueVuelveAFree("Taller Escritura Inventario");

        esFuncionPro(authPost("/api/inventario", w.token(), json(Map.of("nombre", "Nuevo", "precio", 1))));
        esFuncionPro(authPut("/api/inventario/" + w.articulo(), w.token(), json(Map.of("nombre", "Otro", "precio", 2))));
        esFuncionPro(authDelete("/api/inventario/" + w.articulo(), w.token()));
        esFuncionPro(authPost("/api/inventario/" + w.articulo() + "/ajuste", w.token(),
                json(Map.of("delta", 1, "motivo", "x"))));
        esFuncionPro(authPost("/api/inventario/" + w.articulo() + "/archivo", w.token()));
        esFuncionPro(authDelete("/api/inventario/" + w.articulo() + "/archivo", w.token()));
        esFuncionPro(authPost("/api/repuestos", w.token(), json(Map.of(
                "nombre", "Pantalla", "precio", 100, "reparacionId", w.reparacion(),
                "articuloId", w.articulo(), "cantidad", 1))));
    }

    @Test
    void sinPlanProTodaEscrituraDeCobrosEsFuncionPro() throws Exception {
        Taller w = tallerConDatosQueVuelveAFree("Taller Escritura Cobros");

        esFuncionPro(authPost("/api/reparaciones/" + w.reparacion() + "/cobros", w.token(), json(Map.of(
                "monto", 10, "metodo", "EFECTIVO", "operacionId", UUID.randomUUID().toString()))));
        esFuncionPro(authPost("/api/reparaciones/" + w.reparacion() + "/cobros/" + w.cobro() + "/anulacion",
                w.token(), json(Map.of("motivo", "Carga incorrecta"))));
        esFuncionPro(authPut("/api/taller/datos-cobro", w.token(), json(Map.of(
                "alias", "nuevo.mp", "mostrarEnResumen", true))));
        esFuncionPro(mvc.perform(multipart(HttpMethod.PUT, "/api/taller/datos-cobro/qr")
                .file(new MockMultipartFile("file", "qr.png", "image/png", new byte[] {1}))
                .header("Authorization", "Bearer " + w.token())));
        esFuncionPro(authDelete("/api/taller/datos-cobro/qr", w.token()));
    }

    @Test
    void elLimiteDeEmpleadosTieneSuPropioCodigo() throws Exception {
        String t = registrar("Taller Empleados Codigo", "emp-codigo-" + UUID.randomUUID() + "@test.com");
        configurarSuscripcion(t, PlanType.FREE, EstadoSuscripcion.ACTIVA);

        JsonNode error = node(authPost("/api/usuarios", t, json(Map.of(
                "username", "Emp", "email", "emp-" + UUID.randomUUID() + "@test.com", "password", "secret123")))
                .andExpect(status().is(402)));
        assertThat(error.get("code").asText()).isEqualTo("EMPLEADOS_PLAN_FREE");
    }

    private void esFuncionPro(ResultActions accion) throws Exception {
        JsonNode error = node(accion.andExpect(status().is(402)));
        assertThat(error.get("code").asText()).isEqualTo("FUNCION_PRO");
        assertThat(error.get("message").asText()).isNotBlank();
    }
}
