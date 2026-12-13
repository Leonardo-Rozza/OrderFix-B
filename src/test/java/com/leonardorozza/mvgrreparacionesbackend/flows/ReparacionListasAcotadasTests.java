package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Las listas que no se paginan devuelven un arreglo acotado: las 200 órdenes más recientes. */
class ReparacionListasAcotadasTests extends IntegrationTestBase {

    @Test
    void porEquipoYPorEstadoDevuelvenComoMaximoLas200MasRecientes() throws Exception {
        String t = registrar("Taller Tope", "tope@test.com");
        activarPro(t);
        JsonNode primera = node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "119800",
                "equipoMarca", "M", "equipoModelo", "X", "descripcionProblema", "falla")))
                .andExpect(status().isCreated()));
        long equipo = primera.get("equipoId").asLong();
        long ultima = primera.get("reparacion").get("id").asLong();
        for (int i = 0; i < 204; i++) {
            ultima = node(authPost("/api/reparaciones", t, json(Map.of(
                    "equipoId", equipo, "descripcionProblema", "otra " + i)))
                    .andExpect(status().isCreated())).get("id").asLong();
        }

        JsonNode porEquipo = node(authGet("/api/reparaciones/equipo/" + equipo, t).andExpect(status().isOk()));
        JsonNode porEstado = node(authGet("/api/reparaciones/estado?estado=INGRESADO", t).andExpect(status().isOk()));

        for (JsonNode lista : new JsonNode[]{porEquipo, porEstado}) {
            assertThat(lista.isArray()).isTrue();
            assertThat(lista).hasSize(200);
            assertThat(lista.get(0).get("id").asLong()).isEqualTo(ultima);
            assertThat(lista.get(0).get("id").asLong()).isGreaterThan(lista.get(199).get("id").asLong());
        }
    }
}
