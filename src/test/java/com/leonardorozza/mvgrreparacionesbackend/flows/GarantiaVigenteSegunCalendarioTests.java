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
 * "Garantía vigente" is decided with the business calendar, not the JVM clock. The calendar is fixed in
 * 2020, so the warranty (until April 2020) is still running for the workshop even though the real
 * clock is long past it.
 */
class GarantiaVigenteSegunCalendarioTests extends IntegrationTestBase {

    @TestConfiguration(proxyBeanMethods = false)
    static class Calendario2020 {
        @Bean
        @Primary
        BusinessCalendar enero2020() {
            return new BusinessCalendar(
                    Clock.fixed(Instant.parse("2020-01-10T15:00:00Z"), ZoneOffset.UTC), "America/Argentina/Buenos_Aires");
        }
    }

    @Test
    void theWarrantyIsInForceOnTheBusinessCalendar() throws Exception {
        String t = registrar("Taller Garantia Calendario", "gar-cal@test.com");
        long id = node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "1155500701", "equipoMarca", "M", "equipoModelo", "X",
                "descripcionProblema", "z"))).andExpect(status().isCreated())).at("/reparacion/id").asLong();
        authPatch("/api/reparaciones/" + id + "/estado", t, json(Map.of("estado", "EN_PROCESO"))).andExpect(status().isOk());
        authPatch("/api/reparaciones/" + id + "/estado", t, json(Map.of("estado", "COMPLETADO"))).andExpect(status().isOk());
        authPatch("/api/reparaciones/" + id + "/estado", t,
                json(Map.of("estado", "ENTREGADO", "precioFinal", 100))).andExpect(status().isOk());

        JsonNode detalle = node(authGet("/api/reparaciones/" + id, t).andExpect(status().isOk()));
        assertThat(detalle.get("garantiaFin").asText()).isEqualTo("2020-04-09");
        assertThat(detalle.get("garantiaVigente").asBoolean()).isTrue();
    }
}
