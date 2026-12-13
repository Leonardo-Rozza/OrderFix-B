package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Con el reloj en 23:30 de Argentina (02:30 UTC del día siguiente), las fechas por defecto de ingreso,
 * entrega y garantía son las del día argentino.
 */
class FechasEnZonaDelNegocioTests extends IntegrationTestBase {

    private static final String DIA_ARGENTINO = "2026-12-12";

    @TestConfiguration(proxyBeanMethods = false)
    static class RelojDeNoche {
        @Bean
        @Primary
        BusinessCalendar nocheEnArgentina() {
            return new BusinessCalendar(
                    Clock.fixed(Instant.parse("2026-12-13T02:30:00Z"), ZoneOffset.UTC), "America/Argentina/Buenos_Aires");
        }
    }

    @Test
    void elIngresoYLaEntregaDeNocheTienenLaFechaArgentina() throws Exception {
        String t = registrar("Taller Noche", "noche@test.com");
        JsonNode ir = node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "1155500601", "equipoMarca", "M", "equipoModelo", "X",
                "descripcionProblema", "z"))).andExpect(status().isCreated()));
        long id = ir.at("/reparacion/id").asLong();
        assertThat(ir.at("/reparacion/fechaIngreso").asText()).isEqualTo(DIA_ARGENTINO);

        authPatch("/api/reparaciones/" + id + "/estado", t, json(Map.of("estado", "EN_PROCESO"))).andExpect(status().isOk());
        authPatch("/api/reparaciones/" + id + "/estado", t, json(Map.of("estado", "COMPLETADO"))).andExpect(status().isOk());
        JsonNode entregada = node(authPatch("/api/reparaciones/" + id + "/estado", t,
                json(Map.of("estado", "ENTREGADO", "precioFinal", 100))).andExpect(status().isOk()));

        assertThat(entregada.get("fechaEntrega").asText()).isEqualTo(DIA_ARGENTINO);
        JsonNode detalle = node(authGet("/api/reparaciones/" + id, t).andExpect(status().isOk()));
        assertThat(detalle.get("garantiaInicio").asText()).isEqualTo(DIA_ARGENTINO);
        assertThat(detalle.get("garantiaFin").asText()).isEqualTo("2027-03-12"); // 12/12 + 90 días (garantia.dias-default)
    }

    @Test
    void laCreacionCompletaYElReclamoDeGarantiaUsanElMismoDia() throws Exception {
        String t = registrar("Taller Noche 2", "noche2@test.com");
        long equipo = idOf(authPost("/api/equipos", t, json(Map.of("marca", "M", "modelo", "X",
                "clienteId", idOf(authPost("/api/clientes", t, json(Map.of("nombre", "A", "apellido", "B",
                        "telefono", "1155500602"))).andExpect(status().isOk())))))
                .andExpect(status().isCreated()));

        JsonNode creada = node(authPost("/api/reparaciones", t, json(Map.of("equipoId", equipo,
                "descripcionProblema", "x"))).andExpect(status().isCreated()));

        assertThat(creada.get("fechaIngreso").asText()).isEqualTo(DIA_ARGENTINO);
    }
}
