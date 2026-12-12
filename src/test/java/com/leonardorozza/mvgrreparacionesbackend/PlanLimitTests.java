package com.leonardorozza.mvgrreparacionesbackend;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import java.time.Clock;
import java.time.ZoneOffset;
import org.springframework.test.context.TestPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Gating freemium: superado el tope mensual del plan FREE, crear una reparación devuelve 402.
 */
@TestPropertySource(properties = "plan.free.max-reparaciones-mes=1")
class PlanLimitTests extends IntegrationTestBase {

    @Autowired private Clock fixtureClock;

    private String ingresoRapido(String tel) throws Exception {
        return json(Map.of("clienteNombre", "C", "clienteTelefono", tel,
                "equipoMarca", "M", "equipoModelo", "X", "descripcionProblema", "falla"));
    }

    @Test
    void superarElTopeDevuelve402() throws Exception {
        String t = registrar("Taller Limite", "limit@test.com");
        configurarSuscripcion(t, PlanType.FREE, EstadoSuscripcion.ACTIVA);

        authPost("/api/reparaciones/ingreso-rapido", t, ingresoRapido("117001")).andExpect(status().isCreated());
        authPost("/api/reparaciones/ingreso-rapido", t, ingresoRapido("117002")).andExpect(status().is(402));
    }

    @Test
    void expiredPaidTermUsesTheOrdinaryFreeRepairCapWithoutCron() throws Exception {
        String token = registrar("Taller Expired Paid", "expired-paid-limit@test.com");
        var subscription = configurePaidProTerm(token,
                fixtureClock.instant().atZone(ZoneOffset.UTC).minusMonths(2).toInstant());
        var originalDeadline = subscription.getProPaidThrough();
        authPost("/api/reparaciones/ingreso-rapido", token, ingresoRapido("117301")).andExpect(status().isCreated());
        authPost("/api/reparaciones/ingreso-rapido", token, ingresoRapido("117302")).andExpect(status().is(402));
        var durable = suscripcionRepository.findById(subscription.getId()).orElseThrow();
        assertThat(durable.getPlan()).isEqualTo(PlanType.PRO);
        assertThat(durable.getProPaidThrough()).isEqualTo(originalDeadline);
        JsonNode dto = node(authGet("/api/suscripcion", token).andExpect(status().isOk()));
        assertThat(dto.get("plan").asText()).isEqualTo("FREE");
        assertThat(dto.get("limiteReparacionesMes").asInt()).isEqualTo(1);
    }

    @Test
    void trialNoTieneTopeMensual() throws Exception {
        String t = registrar("Taller Trial Sin Limite", "trial-limit@test.com");

        authPost("/api/reparaciones/ingreso-rapido", t, ingresoRapido("117101")).andExpect(status().isCreated());
        authPost("/api/reparaciones/ingreso-rapido", t, ingresoRapido("117102")).andExpect(status().isCreated());
    }

    @Test
    void reclamoEnGarantiaNoConsumeCupo() throws Exception {
        String t = registrar("Taller Gar Limite", "gar-limit@test.com");
        configurarSuscripcion(t, PlanType.FREE, EstadoSuscripcion.ACTIVA);

        // Consume el único cupo del mes
        long repId = node(authPost("/api/reparaciones/ingreso-rapido", t, ingresoRapido("117201"))
                .andExpect(status().isCreated())).get("reparacion").get("id").asLong();
        // Una reparación normal más → 402
        authPost("/api/reparaciones/ingreso-rapido", t, ingresoRapido("117202")).andExpect(status().is(402));

        // Pero un reclamo en garantía del primero SÍ se crea (no consume cupo)
        JsonNode reclamo = node(authPost("/api/reparaciones/" + repId + "/garantia", t,
                json(Map.of("descripcionProblema", "vuelve la misma falla"))).andExpect(status().isCreated()));
        assertThat(reclamo.get("esGarantia").asBoolean()).isTrue();
        assertThat(reclamo.get("reparacionOrigenId").asLong()).isEqualTo(repId);
    }
}
