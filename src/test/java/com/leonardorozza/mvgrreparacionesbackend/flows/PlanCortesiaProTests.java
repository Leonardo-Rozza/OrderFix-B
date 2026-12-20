package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Courtesy PRO granted by SQL: the workshop behaves as PRO until its last day, then reverts to what is stored. */
class PlanCortesiaProTests extends IntegrationTestBase {

    private String tallerConCortesia(LocalDate hasta) throws Exception {
        String token = registrar("Taller Cortesia", "cortesia-" + UUID.randomUUID() + "@test.com");
        configurarSuscripcion(token, PlanType.FREE, EstadoSuscripcion.VENCIDA);
        var s = suscripcionRepository.findByTallerId(tallerIdFromToken(token)).orElseThrow();
        s.setCortesiaProHasta(hasta);
        s.setCortesiaProMotivo("beta tester");
        suscripcionRepository.save(s);
        return token;
    }

    @Test
    void courtesyWorkshopIsProWritableAndExposesOnlyTheEndDate() throws Exception {
        LocalDate hasta = LocalDate.now().plusYears(1);
        String token = tallerConCortesia(hasta);

        JsonNode plan = node(authGet("/api/suscripcion", token).andExpect(status().isOk()));
        assertThat(plan.get("plan").asText()).isEqualTo("PRO");
        assertThat(plan.get("estado").asText()).isEqualTo("ACTIVA");
        assertThat(plan.get("cortesiaProHasta").asText()).isEqualTo(hasta.toString());
        assertThat(plan.get("soloLectura").asBoolean()).isFalse();
        assertThat(plan.get("limiteReparacionesMes").isNull()).isTrue();
        assertThat(plan.get("funciones").get("inventario").asBoolean()).isTrue();
        assertThat(plan.toString()).doesNotContain("beta tester").doesNotContain("motivo");

        authPost("/api/inventario", token, json(Map.of("nombre", "Pantalla", "precio", 100, "stock", 5)))
                .andExpect(status().isCreated());
        authPost("/api/usuarios", token, json(Map.of(
                "username", "Emp", "email", "emp-" + UUID.randomUUID() + "@test.com", "password", "secret123")))
                .andExpect(status().isCreated());
    }

    @Test
    void anExpiredCourtesyRevertsToTheStoredSubscription() throws Exception {
        String token = tallerConCortesia(LocalDate.now().minusDays(2));

        JsonNode plan = node(authGet("/api/suscripcion", token).andExpect(status().isOk()));
        assertThat(plan.get("cortesiaProHasta").isNull()).isTrue();
        assertThat(plan.get("estado").asText()).isEqualTo("VENCIDA");
        assertThat(plan.get("soloLectura").asBoolean()).isTrue();
        authPost("/api/inventario", token, json(Map.of("nombre", "Pantalla", "precio", 100, "stock", 5)))
                .andExpect(status().is(402));
    }
}
