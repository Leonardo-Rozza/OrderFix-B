package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.MercadoPagoSubscriptionStateService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PlanGatingTests extends IntegrationTestBase {

    @Autowired
    private MercadoPagoProperties mercadoPagoProperties;

    @Autowired private Clock fixtureClock;
    @Autowired private MercadoPagoSubscriptionStateService paymentState;

    @Test
    void freeActivoNoAccedeAFuncionesProYExponeCapacidades() throws Exception {
        String t = registrar("Taller Free", "gating-free@test.com");
        long reparacionId = node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "Cliente",
                "clienteTelefono", "118201",
                "equipoMarca", "Samsung",
                "equipoModelo", "A54",
                "descripcionProblema", "Pantalla")))
                .andExpect(status().isCreated())).at("/reparacion/id").asLong();
        configurarSuscripcion(t, PlanType.FREE, EstadoSuscripcion.ACTIVA);

        // Reads stay open without the plan; writes are 402 FUNCION_PRO.
        authGet("/api/inventario", t).andExpect(status().isOk());
        authGet("/api/caja", t).andExpect(status().isOk());
        authGet("/api/reparaciones/" + reparacionId + "/resumen-digital", t).andExpect(status().isOk());
        authGet("/api/reparaciones/" + reparacionId + "/recibo", t).andExpect(status().isOk());
        authPost("/api/inventario", t, json(Map.of("nombre", "A", "precio", 1))).andExpect(status().is(402));
        JsonNode cobroError = node(authPost("/api/reparaciones/" + reparacionId + "/cobros", t, json(Map.of(
                "monto", 10, "metodo", "EFECTIVO")))
                .andExpect(status().is(402)));
        assertThat(cobroError.get("code").asText()).isEqualTo("FUNCION_PRO");
        assertThat(cobroError.get("message").asText())
                .contains("cobros manuales", "resumen digital")
                .doesNotContain("caja", "recibo");

        // El dashboard es FREE
        authGet("/api/dashboard", t).andExpect(status().isOk());

        JsonNode funciones = node(authGet("/api/suscripcion", t).andExpect(status().isOk())).get("funciones");
        assertThat(funciones.get("inventario").asBoolean()).isFalse();
        assertThat(funciones.get("cobros").asBoolean()).isFalse();
        assertThat(funciones.get("empleadosMultiples").asBoolean()).isFalse();
    }

    @Test
    void trialAccedeAFuncionesProAunqueElPlanComercialSeaFree() throws Exception {
        String t = registrar("Taller Trial", "gating-trial@test.com");
        long reparacionId = node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "Cliente",
                "clienteTelefono", "118202",
                "equipoMarca", "Apple",
                "equipoModelo", "iPhone",
                "descripcionProblema", "Carga")))
                .andExpect(status().isCreated())).at("/reparacion/id").asLong();

        authGet("/api/inventario", t).andExpect(status().isOk());
        authGet("/api/caja", t).andExpect(status().isOk());
        authGet("/api/reparaciones/" + reparacionId + "/resumen-digital", t)
                .andExpect(status().isOk());
        authGet("/api/reparaciones/" + reparacionId + "/recibo", t)
                .andExpect(status().isOk());

        JsonNode funciones = node(authGet("/api/suscripcion", t).andExpect(status().isOk())).get("funciones");
        assertThat(funciones.get("inventario").asBoolean()).isTrue();
        assertThat(funciones.get("cobros").asBoolean()).isTrue();
        assertThat(funciones.get("empleadosMultiples").asBoolean()).isTrue();
    }

    @Test
    void proAccedeAFuncionesProYCapacidadesEnTrue() throws Exception {
        String t = registrar("Taller Pro", "gating-pro@test.com");
        activarPro(t);

        authGet("/api/inventario", t).andExpect(status().isOk());
        authGet("/api/caja", t).andExpect(status().isOk());

        JsonNode funciones = node(authGet("/api/suscripcion", t).andExpect(status().isOk())).get("funciones");
        assertThat(funciones.get("inventario").asBoolean()).isTrue();
        assertThat(funciones.get("cobros").asBoolean()).isTrue();
        assertThat(funciones.get("empleadosMultiples").asBoolean()).isTrue();
    }

    @Test
    void confirmedRenewalCancellationRetainsPaidApiCapabilitiesAndDeadline() throws Exception {
        String token = registrar("Taller Paid Cancel", "paid-cancel-gating@test.com");
        var subscription = configurePaidProTerm(token, fixtureClock.instant().minusSeconds(1));
        var deadline = subscription.getProPaidThrough();
        long workshopId = subscription.getTaller().getId();
        paymentState.applyLocalCancellation(workshopId, paymentState.cancellationState(workshopId));
        authGet("/api/inventario", token).andExpect(status().isOk());
        JsonNode dto = node(authGet("/api/suscripcion", token).andExpect(status().isOk()));
        assertThat(dto.get("plan").asText()).isEqualTo("PRO");
        assertThat(dto.get("renovacionCancelada").asBoolean()).isTrue();
        assertThat(Instant.parse(dto.get("accesoProHasta").asText())).isEqualTo(deadline);
        assertThat(dto.get("funciones").get("inventario").asBoolean()).isTrue();
        assertThat(dto.get("limiteReparacionesMes").isNull()).isTrue();
    }

    @Test
    void expiredPaidTermIsFreeAcrossApiFeaturesWithoutMutatingEvidence() throws Exception {
        String token = registrar("Taller Paid Expired", "paid-expired-gating@test.com");
        var subscription = configurePaidProTerm(token,
                fixtureClock.instant().atZone(ZoneOffset.UTC).minusMonths(2).toInstant());
        var deadline = subscription.getProPaidThrough();
        authGet("/api/inventario", token).andExpect(status().isOk());
        authPost("/api/inventario", token, json(Map.of("nombre", "A", "precio", 1))).andExpect(status().is(402));
        JsonNode dto = node(authGet("/api/suscripcion", token).andExpect(status().isOk()));
        assertThat(dto.get("plan").asText()).isEqualTo("FREE");
        assertThat(dto.get("estado").asText()).isEqualTo("ACTIVA");
        assertThat(Instant.parse(dto.get("accesoProHasta").asText())).isEqualTo(deadline);
        assertThat(dto.get("funciones").get("inventario").asBoolean()).isFalse();
        assertThat(suscripcionRepository.findById(subscription.getId()).orElseThrow().getProPaidThrough()).isEqualTo(deadline);
    }

    @Test
    void proVencidoNoAccedeAFuncionesPro() throws Exception {
        String t = registrar("Taller Pro Vencido", "gating-pro-vencido@test.com");
        configurarSuscripcion(t, PlanType.PRO, EstadoSuscripcion.VENCIDA);

        authPost("/api/inventario", t, json(Map.of("nombre", "A", "precio", 1))).andExpect(status().is(402));
        authGet("/api/caja", t).andExpect(status().isOk());

        JsonNode funciones = node(authGet("/api/suscripcion", t).andExpect(status().isOk())).get("funciones");
        assertThat(funciones.get("inventario").asBoolean()).isFalse();
        assertThat(funciones.get("cobros").asBoolean()).isFalse();
        assertThat(funciones.get("empleadosMultiples").asBoolean()).isFalse();
    }

    @Test
    void proCanceladoNoAccedeAFuncionesPro() throws Exception {
        String t = registrar("Taller Pro Cancelado", "gating-pro-cancelado@test.com");
        configurarSuscripcion(t, PlanType.PRO, EstadoSuscripcion.CANCELADA);

        authPost("/api/inventario", t, json(Map.of("nombre", "A", "precio", 1))).andExpect(status().is(402));
        authGet("/api/caja", t).andExpect(status().isOk());

        JsonNode funciones = node(authGet("/api/suscripcion", t).andExpect(status().isOk())).get("funciones");
        assertThat(funciones.get("inventario").asBoolean()).isFalse();
        assertThat(funciones.get("cobros").asBoolean()).isFalse();
        assertThat(funciones.get("empleadosMultiples").asBoolean()).isFalse();
    }

    @Test
    void agregarSegundoEmpleadoEsPro() throws Exception {
        String free = registrar("Taller Emp Free", "emp-free@test.com");
        configurarSuscripcion(free, PlanType.FREE, EstadoSuscripcion.ACTIVA);
        authPost("/api/usuarios", free, json(Map.of(
                "username", "Emp", "email", "emp1@test.com", "password", "secret123")))
                .andExpect(status().is(402));

        String pro = registrar("Taller Emp Pro", "emp-pro@test.com");
        activarPro(pro);
        authPost("/api/usuarios", pro, json(Map.of(
                "username", "Emp", "email", "emp2@test.com", "password", "secret123")))
                .andExpect(status().isCreated());
    }

    @Test
    void laOfertaEsDelTitularYElEmpleadoNoLaLeeNiContrata() throws Exception {
        String admin = registrar("Taller Oferta", "oferta-admin@test.com");
        activarPro(admin);
        authPost("/api/usuarios", admin, json(Map.of(
                "username", "Empleado Oferta", "email", "oferta-empleado@test.com", "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail("oferta-empleado@test.com");
        String empleado = login("oferta-empleado@test.com", "secret123");

        JsonNode respuesta = node(authGet("/api/suscripcion", admin).andExpect(status().isOk()));
        JsonNode oferta = respuesta.get("ofertaPro");
        assertThat(oferta).isNotNull();
        assertThat(oferta.isObject()).isTrue();
        // Exact list: nothing from the provider's private configuration may join the offer.
        assertThat(oferta.fieldNames()).toIterable().containsExactlyInAnyOrder(
                "precioMensual", "moneda", "contratacionDisponible", "precioDespues", "mesesPromocion");
        assertThat(oferta.get("precioMensual").isNumber()).isTrue();
        assertThat(oferta.get("precioMensual").decimalValue())
                .isEqualByComparingTo(mercadoPagoProperties.getAmount());
        assertThat(oferta.get("moneda").asText())
                .isEqualTo(mercadoPagoProperties.getCurrency().trim().toUpperCase(Locale.ROOT));
        assertThat(oferta.get("contratacionDisponible").isBoolean()).isTrue();
        assertThat(oferta.get("contratacionDisponible").asBoolean()).isFalse();
        assertThat(respuesta.get("funciones").get("cobros").asBoolean()).isTrue();
        assertThat(respuesta.get("plan").asText()).isEqualTo("PRO");

        JsonNode vistaEmpleado = node(authGet("/api/suscripcion", empleado).andExpect(status().isOk()));
        // The offer depends on what this workshop already paid (months of promotion left), so it is billing.
        assertThat(vistaEmpleado.get("ofertaPro").isNull()).isTrue();
        assertThat(vistaEmpleado.get("funciones")).isEqualTo(respuesta.get("funciones"));
        authPost("/api/pagos/suscripcion", empleado).andExpect(status().isForbidden());
        authPost("/api/pagos/suscripcion/cancelar", empleado).andExpect(status().isForbidden());
        assertThat(node(authGet("/api/suscripcion", admin).andExpect(status().isOk())).get("plan").asText())
                .isEqualTo("PRO");
    }
}
