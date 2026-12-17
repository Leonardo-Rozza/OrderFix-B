package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** PL3: an ended trial stops being PRO the same day (Argentine date), without waiting for the cron. */
@TestPropertySource(properties = "plan.free.max-reparaciones-mes=1")
class PlanTrialYSuscripcionTests extends IntegrationTestBase {

    @Autowired private BusinessCalendar calendario;

    private Suscripcion trialQueTermina(String token, LocalDate fin) throws Exception {
        Suscripcion s = suscripcionRepository.findByTallerId(tallerIdFromToken(token)).orElseThrow();
        s.setPlan(PlanType.FREE);
        s.setEstado(EstadoSuscripcion.TRIAL);
        s.setFechaFinTrial(fin);
        return suscripcionRepository.save(s);
    }

    private String ingreso(String tel) throws Exception {
        return json(Map.of("clienteNombre", "C", "clienteTelefono", tel,
                "equipoMarca", "M", "equipoModelo", "X", "descripcionProblema", "falla"));
    }

    @Test
    void unTrialQueTerminoAyerYaNoEsProAunqueElCronNoCorrio() throws Exception {
        String t = registrar("Taller Trial Ayer", "trial-ayer-" + UUID.randomUUID() + "@test.com");
        Suscripcion s = trialQueTermina(t, calendario.hoy().minusDays(1));

        JsonNode dto = node(authGet("/api/suscripcion", t).andExpect(status().isOk()));
        assertThat(dto.get("plan").asText()).isEqualTo("FREE");
        assertThat(dto.get("estado").asText()).isEqualTo("ACTIVA");
        assertThat(dto.get("limiteReparacionesMes").asInt()).isEqualTo(1);
        assertThat(dto.get("funciones").get("inventario").asBoolean()).isFalse();
        assertThat(dto.get("soloLectura").asBoolean()).isTrue();
        assertThat(dto.get("diasRestantesPrueba").isNull()).isTrue();
        authPost("/api/inventario", t, json(Map.of("nombre", "A", "precio", 1))).andExpect(status().is(402));
        // The free quota applies right away.
        authPost("/api/reparaciones/ingreso-rapido", t, ingreso("118301")).andExpect(status().isCreated());
        authPost("/api/reparaciones/ingreso-rapido", t, ingreso("118302")).andExpect(status().is(402));
        // The cron has not touched the row: it still persists TRIAL until it runs.
        assertThat(suscripcionRepository.findById(s.getId()).orElseThrow().getEstado())
                .isEqualTo(EstadoSuscripcion.TRIAL);
    }

    @Test
    void unTrialQueTerminaHoySigueSiendoProConCeroDiasRestantes() throws Exception {
        String t = registrar("Taller Trial Hoy", "trial-hoy-" + UUID.randomUUID() + "@test.com");
        trialQueTermina(t, calendario.hoy());

        JsonNode dto = node(authGet("/api/suscripcion", t).andExpect(status().isOk()));
        assertThat(dto.get("estado").asText()).isEqualTo("TRIAL");
        assertThat(dto.get("diasRestantesPrueba").asInt()).isZero();
        assertThat(dto.get("soloLectura").asBoolean()).isFalse();
        assertThat(dto.get("funciones").get("inventario").asBoolean()).isTrue();
        authPost("/api/reparaciones/ingreso-rapido", t, ingreso("118311")).andExpect(status().isCreated());
        authPost("/api/reparaciones/ingreso-rapido", t, ingreso("118312")).andExpect(status().isCreated());
    }

    @Test
    void diasRestantesCuentaDesdeHoyEnFechaArgentina() throws Exception {
        String t = registrar("Taller Trial Manana", "trial-manana-" + UUID.randomUUID() + "@test.com");
        trialQueTermina(t, calendario.hoy().plusDays(1));
        assertThat(node(authGet("/api/suscripcion", t).andExpect(status().isOk()))
                .get("diasRestantesPrueba").asInt()).isEqualTo(1);

        trialQueTermina(t, calendario.hoy().plusDays(14));
        assertThat(node(authGet("/api/suscripcion", t).andExpect(status().isOk()))
                .get("diasRestantesPrueba").asInt()).isEqualTo(14);
    }

    @Test
    void soloLecturaEsFalsoConProYVerdaderoSinAccesoPro() throws Exception {
        String pro = registrar("Taller SL Pro", "sl-pro-" + UUID.randomUUID() + "@test.com");
        activarPro(pro);
        JsonNode dto = node(authGet("/api/suscripcion", pro).andExpect(status().isOk()));
        assertThat(dto.get("soloLectura").asBoolean()).isFalse();
        assertThat(dto.get("diasRestantesPrueba").isNull()).isTrue();

        String free = registrar("Taller SL Free", "sl-free-" + UUID.randomUUID() + "@test.com");
        configurarSuscripcion(free, PlanType.FREE, EstadoSuscripcion.ACTIVA);
        assertThat(node(authGet("/api/suscripcion", free).andExpect(status().isOk()))
                .get("soloLectura").asBoolean()).isTrue();
    }

    @Test
    void unaCreacionFallidaNoConsumeCupo() throws Exception {
        String t = registrar("Taller Cupo Tx", "cupo-tx-" + UUID.randomUUID() + "@test.com");
        configurarSuscripcion(t, PlanType.FREE, EstadoSuscripcion.ACTIVA);

        // Missing required fields: the creation fails after (or before) the quota step; nothing is consumed.
        authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of("clienteNombre", "C")))
                .andExpect(status().isBadRequest());
        authPost("/api/reparaciones", t, json(Map.of("equipoId", 999999, "descripcionProblema", "x")))
                .andExpect(status().isNotFound());

        assertThat(node(authGet("/api/suscripcion", t).andExpect(status().isOk()))
                .get("reparacionesEsteMes").asInt()).isZero();
        authPost("/api/reparaciones/ingreso-rapido", t, ingreso("118321")).andExpect(status().isCreated());
    }

    @Test
    void ambasCreacionesDeOrdenCorrenEnUnaTransaccionParaQueUnFalloDevuelvaElCupo() throws Exception {
        // PL11: the quota counter is incremented inside the creation transaction, so a failure rolls it back.
        var type = com.leonardorozza.mvgrreparacionesbackend.reparaciones.ReparacionCreacionService.class;
        assertThat(type.isAnnotationPresent(org.springframework.transaction.annotation.Transactional.class)).isTrue();
        for (String metodo : new String[] {"crear", "crearIngresoRapido"}) {
            var m = java.util.Arrays.stream(type.getDeclaredMethods())
                    .filter(x -> x.getName().equals(metodo)).findFirst().orElseThrow();
            assertThat(m.isAnnotationPresent(org.springframework.transaction.annotation.Transactional.class)
                    && !m.getAnnotation(org.springframework.transaction.annotation.Transactional.class)
                            .propagation().equals(org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
                    || type.isAnnotationPresent(org.springframework.transaction.annotation.Transactional.class)).isTrue();
        }
    }
}
