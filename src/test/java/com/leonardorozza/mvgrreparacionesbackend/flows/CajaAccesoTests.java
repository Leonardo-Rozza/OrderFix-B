package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The caja is workshop-wide money: employees only see today's, and only when the workshop turned it on. */
class CajaAccesoTests extends IntegrationTestBase {

    @Autowired private BusinessCalendar businessCalendar;

    private String empleado(String adminToken, String email) throws Exception {
        authPost("/api/usuarios", adminToken, json(Map.of(
                "username", "Empleado", "email", email, "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail(email);
        return login(email, "secret123");
    }

    private void interruptor(String adminToken, boolean valor) throws Exception {
        authPut("/api/taller/datos-cobro", adminToken, json(Map.of(
                "mostrarEnResumen", true, "empleadosVenCajaDelDia", valor)))
                .andExpect(status().isOk());
    }

    @Test
    void adminVeLaCajaDeCualquierRango() throws Exception {
        String admin = registrar("Taller Caja Admin", "caja-admin@test.com");
        activarPro(admin);
        LocalDate hoy = businessCalendar.hoy();

        authGet("/api/caja", admin).andExpect(status().isOk());
        authGet("/api/caja?desde=" + hoy.minusDays(30) + "&hasta=" + hoy, admin).andExpect(status().isOk());
    }

    @Test
    void conElInterruptorApagadoElEmpleadoNoVeLaCaja() throws Exception {
        String admin = registrar("Taller Caja Off", "caja-off-admin@test.com");
        activarPro(admin);
        String user = empleado(admin, "caja-off-user@test.com");

        JsonNode error = node(authGet("/api/caja", user).andExpect(status().isForbidden()));
        assertThat(error.get("code").asText()).isEqualTo("CAJA_SOLO_ADMIN");
        assertThat(error.get("message").asText()).isEqualTo("La caja la ve solo un administrador.");

        String hoy = businessCalendar.hoy().toString();
        authGet("/api/caja?desde=" + hoy + "&hasta=" + hoy, user).andExpect(status().isForbidden());
    }

    @Test
    void conElInterruptorEncendidoElEmpleadoVeSoloLaCajaDeHoy() throws Exception {
        String admin = registrar("Taller Caja On", "caja-on-admin@test.com");
        activarPro(admin);
        String user = empleado(admin, "caja-on-user@test.com");
        interruptor(admin, true);
        LocalDate hoy = businessCalendar.hoy();

        authGet("/api/caja", user).andExpect(status().isOk());
        authGet("/api/caja?desde=" + hoy + "&hasta=" + hoy, user).andExpect(status().isOk());
        authGet("/api/caja?desde=" + hoy, user).andExpect(status().isOk());
        authGet("/api/caja?hasta=" + hoy, user).andExpect(status().isOk());

        for (String rango : new String[]{
                "?desde=" + hoy.minusDays(1) + "&hasta=" + hoy.minusDays(1),
                "?desde=" + hoy.minusDays(7) + "&hasta=" + hoy,
                "?desde=" + hoy + "&hasta=" + hoy.plusDays(1),
                "?desde=" + hoy.minusDays(1)}) {
            JsonNode error = node(authGet("/api/caja" + rango, user).andExpect(status().isForbidden()));
            assertThat(error.get("code").asText()).as(rango).isEqualTo("CAJA_SOLO_DEL_DIA");
            assertThat(error.get("message").asText()).isEqualTo("Solo podés ver la caja de hoy.");
        }
    }

    @Test
    void elInterruptorSeLeeParaTodosPeroSoloElAdminLoCambia() throws Exception {
        String admin = registrar("Taller Caja Switch", "caja-switch-admin@test.com");
        activarPro(admin);
        String user = empleado(admin, "caja-switch-user@test.com");

        // Default: off, visible to everyone in the workshop (datos-cobro and perfil).
        assertThat(node(authGet("/api/taller/datos-cobro", user).andExpect(status().isOk()))
                .get("empleadosVenCajaDelDia").asBoolean()).isFalse();
        assertThat(node(authGet("/api/perfil", user).andExpect(status().isOk()))
                .at("/taller/empleadosVenCajaDelDia").asBoolean()).isFalse();

        authPut("/api/taller/datos-cobro", user, json(Map.of(
                "mostrarEnResumen", true, "empleadosVenCajaDelDia", true)))
                .andExpect(status().isForbidden());
        assertThat(node(authGet("/api/taller/datos-cobro", admin).andExpect(status().isOk()))
                .get("empleadosVenCajaDelDia").asBoolean()).isFalse();

        interruptor(admin, true);
        assertThat(node(authGet("/api/taller/datos-cobro", user).andExpect(status().isOk()))
                .get("empleadosVenCajaDelDia").asBoolean()).isTrue();
        assertThat(node(authGet("/api/perfil", user).andExpect(status().isOk()))
                .at("/taller/empleadosVenCajaDelDia").asBoolean()).isTrue();

        // Absent in a later PUT: the current value is kept.
        authPut("/api/taller/datos-cobro", admin, json(Map.of("mostrarEnResumen", false)))
                .andExpect(status().isOk());
        assertThat(node(authGet("/api/taller/datos-cobro", admin).andExpect(status().isOk()))
                .get("empleadosVenCajaDelDia").asBoolean()).isTrue();

        interruptor(admin, false);
        authGet("/api/caja", user).andExpect(status().isForbidden());
    }

    @Test
    void elInterruptorDeUnTallerNoAbreLaCajaDeOtro() throws Exception {
        String adminA = registrar("Taller Caja Aislada A", "caja-iso-a@test.com");
        activarPro(adminA);
        String adminB = registrar("Taller Caja Aislada B", "caja-iso-b@test.com");
        activarPro(adminB);
        String userB = empleado(adminB, "caja-iso-user-b@test.com");
        interruptor(adminA, true);

        authGet("/api/caja", userB).andExpect(status().isForbidden());
    }

    @Test
    void elEmpleadoSigueCobrandoYVeLosCobrosDeLaOrden() throws Exception {
        String admin = registrar("Taller Caja Orden", "caja-orden-admin@test.com");
        activarPro(admin);
        String user = empleado(admin, "caja-orden-user@test.com");
        long reparacionId = node(authPost("/api/reparaciones/ingreso-rapido", admin, json(Map.of(
                "clienteNombre", "Cliente", "clienteTelefono", "119555",
                "equipoMarca", "Samsung", "equipoModelo", "A54",
                "descripcionProblema", "Pantalla", "precioEstimado", 20000)))
                .andExpect(status().isCreated())).at("/reparacion/id").asLong();

        authPost("/api/reparaciones/" + reparacionId + "/cobros", user,
                json(Map.of("monto", 5000, "metodo", "EFECTIVO"))).andExpect(status().isCreated());
        authGet("/api/reparaciones/" + reparacionId + "/cobros", user).andExpect(status().isOk());
        authGet("/api/reparaciones/" + reparacionId + "/resumen-digital", user).andExpect(status().isOk());
        authGet("/api/reparaciones/" + reparacionId + "/recibo", user).andExpect(status().isOk());
    }

    @Test
    void elEmpleadoNoDescargaElExcelDelTaller() throws Exception {
        String admin = registrar("Taller Caja Export", "caja-export-admin@test.com");
        activarPro(admin);
        String user = empleado(admin, "caja-export-user@test.com");

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/export/excel").header("Authorization", "Bearer " + user))
                .andExpect(status().isForbidden());
    }
}
