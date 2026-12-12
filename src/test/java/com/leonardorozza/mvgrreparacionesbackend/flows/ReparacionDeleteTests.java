package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ReparacionDeleteTests extends IntegrationTestBase {

    @Test
    void noSePuedeBorrarUnaOrdenConRepuestosOPresupuestosYElStockNoSeToca() throws Exception {
        String t = registrar("Taller Del", "del-ok@test.com");
        activarPro(t);

        long artId = idOf(authPost("/api/inventario", t, json(Map.of(
                "nombre", "Modulo", "precio", 9000, "stock", 10, "stockMinimo", 0)))
                .andExpect(status().isCreated()));

        long repId = node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "119501",
                "equipoMarca", "M", "equipoModelo", "X", "descripcionProblema", "z")))
                .andExpect(status().isCreated())).get("reparacion").get("id").asLong();

        // usa 4 del stock (10 → 6)
        authPost("/api/repuestos", t, json(Map.of(
                "nombre", "Modulo", "precio", 9000, "reparacionId", repId, "articuloId", artId, "cantidad", 4)))
                .andExpect(status().isCreated());
        assertThat(node(authGet("/api/inventario/" + artId, t)).get("stock").asInt()).isEqualTo(6);

        // y tiene un presupuesto
        authPost("/api/reparaciones/" + repId + "/presupuestos", t, json(Map.of(
                "items", List.of(Map.of("descripcion", "Modulo", "cantidad", 1, "precioUnitario", 9000)))))
                .andExpect(status().isCreated());

        // P4: con repuestos o presupuestos ya no es un error de carga → 409 y nada cambia
        JsonNode error = node(authDelete("/api/reparaciones/" + repId, t).andExpect(status().isConflict()));
        assertThat(error.get("code").asText()).isEqualTo("REPARACION_NO_ELIMINABLE");
        assertThat(node(authGet("/api/inventario/" + artId, t)).get("stock").asInt()).isEqualTo(6);
        authGet("/api/reparaciones/" + repId, t).andExpect(status().isOk());
    }

    @Test
    void noSePuedeBorrarReparacionConCobros() throws Exception {
        String t = registrar("Taller Del2", "del-cobro@test.com");
        activarPro(t);

        long repId = node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "119502",
                "equipoMarca", "M", "equipoModelo", "X", "descripcionProblema", "z", "precioEstimado", 5000)))
                .andExpect(status().isCreated())).get("reparacion").get("id").asLong();

        long cobroId = idOf(authPost("/api/reparaciones/" + repId + "/cobros", t,
                json(Map.of("monto", 5000, "metodo", "EFECTIVO")))
                .andExpect(status().isCreated()));

        // borrar bloqueado → 409 con código, y la reparación sigue existiendo
        JsonNode error = node(authDelete("/api/reparaciones/" + repId, t).andExpect(status().isConflict()));
        assertThat(error.get("code").asText()).isEqualTo("REPARACION_NO_ELIMINABLE");
        authPost("/api/reparaciones/" + repId + "/cobros/" + cobroId + "/anulacion", t,
                json(Map.of("motivo", "Cobro cargado por error")))
                .andExpect(status().isOk());
        // La anulación conserva el movimiento histórico: la baja continúa bloqueada.
        authDelete("/api/reparaciones/" + repId, t).andExpect(status().isConflict());
        authGet("/api/reparaciones/" + repId, t).andExpect(status().isOk());
    }
}
