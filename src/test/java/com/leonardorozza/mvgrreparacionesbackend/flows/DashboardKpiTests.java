package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Inicio KPIs: money (ADMIN only), the workshop floor and technicians, each from a small seeded scenario. */
class DashboardKpiTests extends IntegrationTestBase {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private BusinessCalendar calendar;

    private int phone = 0;

    private long orden(String token, int precio) throws Exception {
        return node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", "Cliente", "clienteTelefono", "1194" + (100 + phone++) + "7",
                "equipoMarca", "Samsung", "equipoModelo", "A54",
                "descripcionProblema", "Pantalla", "precioEstimado", precio)))
                .andExpect(status().isCreated())).at("/reparacion/id").asLong();
    }

    private long cobro(String token, long ordenId, int monto) throws Exception {
        return idOf(authPost("/api/reparaciones/" + ordenId + "/cobros", token,
                json(Map.of("monto", monto, "metodo", "EFECTIVO"))).andExpect(status().isCreated()));
    }

    private void estado(long id, EstadoReparacion estado, Long tecnicoId, LocalDate estimada,
                        LocalDate ingreso, LocalDate entrega, LocalDateTime actualizada) {
        jdbc.update("""
                UPDATE reparaciones SET estado = ?, tecnico_id = ?, fecha_estimada_entrega = ?,
                       fecha_ingreso = ?, fecha_entrega = ?, updated_at = ?, estado_desde = ? WHERE id = ?""",
                estado.name(), tecnicoId, estimada, ingreso, entrega, actualizada, actualizada, id);
    }

    private String empleado(String adminToken, String email) throws Exception {
        authPost("/api/usuarios", adminToken, json(Map.of(
                "username", "Tecnico", "email", email, "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail(email);
        return login(email, "secret123");
    }

    private long userId(String adminToken, String email) throws Exception {
        for (JsonNode u : node(authGet("/api/usuarios", adminToken).andExpect(status().isOk()))) {
            if (email.equals(u.get("email").asText())) {
                return u.get("id").asLong();
            }
        }
        throw new IllegalStateException(email);
    }

    private JsonNode dashboard(String token) throws Exception {
        return node(authGet("/api/dashboard", token).andExpect(status().isOk()));
    }

    private static JsonNode tecnico(JsonNode dashboard, Long id) {
        for (JsonNode t : dashboard.get("tecnicos")) {
            if (id == null ? t.get("tecnicoId").isNull() : t.get("tecnicoId").asLong() == id) {
                return t;
            }
        }
        return null;
    }

    @Test
    void elTallerNuevoMuestraTodoEnCeroYElTrialSinLimite() throws Exception {
        String admin = registrar("Taller Dash Vacio", "dash-vacio@test.com");

        JsonNode d = dashboard(admin);

        assertThat(d.get("reparacionesPorEstado").size()).isEqualTo(EstadoReparacion.values().length);
        for (EstadoReparacion e : EstadoReparacion.values()) {
            assertThat(d.at("/reparacionesPorEstado/" + e.name()).asLong()).as(e.name()).isZero();
        }
        assertThat(d.get("totalReparaciones").asLong()).isZero();
        assertThat(d.get("estadoSuscripcion").asText()).isEqualTo("TRIAL");
        assertThat(d.get("limiteReparacionesMes").isNull()).isTrue();
        assertThat(d.get("cupoUsadoMes").asLong()).isZero();
        assertThat(d.at("/dinero/cobradoHoy").asInt()).isZero();
        assertThat(d.at("/dinero/ticketPromedioMes").isNull()).isTrue();
        assertThat(d.at("/taller/diasDemora").asInt()).isEqualTo(7);
        assertThat(d.at("/taller/tiempoPromedioDias").isNull()).isTrue();
        assertThat(d.get("tecnicos")).isEmpty();
    }

    @Test
    void elPlanFreeActivoMuestraElTopeYElCupoUsadoCoincideConSuscripcion() throws Exception {
        String admin = registrar("Taller Dash Free", "dash-free@test.com");
        configurarSuscripcion(admin, PlanType.FREE, EstadoSuscripcion.ACTIVA);
        orden(admin, 1000);
        orden(admin, 2000);

        JsonNode d = dashboard(admin);
        JsonNode suscripcion = node(authGet("/api/suscripcion", admin).andExpect(status().isOk()));

        assertThat(d.get("plan").asText()).isEqualTo("FREE");
        assertThat(d.get("limiteReparacionesMes").isNull()).isFalse();
        assertThat(d.get("limiteReparacionesMes").asInt())
                .isEqualTo(suscripcion.get("limiteReparacionesMes").asInt());
        assertThat(d.get("cupoUsadoMes").asLong()).isEqualTo(2);
        assertThat(d.get("cupoUsadoMes").asLong()).isEqualTo(suscripcion.get("reparacionesEsteMes").asLong());
    }

    @Test
    void losKpisSalenDeUnEscenarioSembrado() throws Exception {
        String admin = registrar("Taller Dash Kpi", "dash-kpi@test.com");
        activarPro(admin);
        String user = empleado(admin, "dash-kpi-user@test.com");
        long userId = userId(admin, "dash-kpi-user@test.com");
        long adminId = userId(admin, "dash-kpi@test.com");

        LocalDate hoy = calendar.hoy();
        LocalDateTime ahora = LocalDateTime.now();
        LocalDateTime inicioMes = calendar.inicioDelDia(hoy.withDayOfMonth(1));

        // o1 COMPLETADO, parcialmente cobrado, listo hace 10 dias, sin tecnico.
        long o1 = orden(admin, 10000);
        cobro(admin, o1, 4000);
        // o2 LISTO_SIN_REPARAR sin cobros, recien listo, del empleado.
        long o2 = orden(admin, 5000);
        // o3 ENTREGADO y pagado; el cobro anulado no cuenta.
        long o3 = orden(admin, 8000);
        long anulado = cobro(admin, o3, 3000);
        authPost("/api/reparaciones/" + o3 + "/cobros/" + anulado + "/anulacion", admin,
                json(Map.of("motivo", "Error de carga"))).andExpect(status().isOk());
        cobro(admin, o3, 8000);
        // o4 ENTREGADO con saldo; un cobro es de un mes anterior (cuenta para el saldo, no para la caja del mes).
        long o4 = orden(admin, 12000);
        cobro(admin, o4, 2000);
        long viejo = cobro(admin, o4, 700);
        jdbc.update("UPDATE cobros SET created_at = ? WHERE id = ?", inicioMes.minusDays(1), viejo);
        // o5 CANCELADO con un cobro: ni activa ni pendiente.
        long o5 = orden(admin, 7000);
        cobro(admin, o5, 1000);
        // o6 EN_PROCESO atrasada, del empleado.
        long o6 = orden(admin, 9000);
        // o7 PRESUPUESTADO esperando respuesta, sin tecnico.
        long o7 = orden(admin, 3000);
        authPost("/api/reparaciones/" + o7 + "/presupuestos", admin, json(Map.of("items", List.of(
                Map.of("descripcion", "Mano de obra", "cantidad", 1, "precioUnitario", 3000)))))
                .andExpect(status().isCreated());
        // o8 INGRESADO atrasada, del admin.
        long o8 = orden(admin, 1500);
        // o9 PRESUPUESTADO con presupuesto vencido: no espera al cliente.
        long o9 = orden(admin, 2500);
        authPost("/api/reparaciones/" + o9 + "/presupuestos", admin, json(Map.of("items", List.of(
                Map.of("descripcion", "Mano de obra", "cantidad", 1, "precioUnitario", 2500)))))
                .andExpect(status().isCreated());
        jdbc.update("UPDATE presupuestos SET valido_hasta = ? WHERE reparacion_id = ?", ahora.minusDays(2), o9);

        estado(o1, EstadoReparacion.COMPLETADO, null, hoy.minusDays(3), hoy.minusDays(12), null, ahora.minusDays(10));
        estado(o2, EstadoReparacion.LISTO_SIN_REPARAR, userId, hoy.minusDays(1), hoy.minusDays(2), null, ahora);
        estado(o3, EstadoReparacion.ENTREGADO, adminId, null, hoy.minusDays(4), hoy, ahora);
        estado(o4, EstadoReparacion.ENTREGADO, userId, null, hoy.minusDays(2), hoy, ahora);
        estado(o5, EstadoReparacion.CANCELADO, null, hoy.minusDays(9), hoy.minusDays(10), null, ahora);
        estado(o6, EstadoReparacion.EN_PROCESO, userId, hoy.minusDays(1), hoy.minusDays(5), null, ahora);
        estado(o8, EstadoReparacion.INGRESADO, adminId, hoy.minusDays(2), hoy.minusDays(2), null, ahora);
        jdbc.update("UPDATE reparaciones SET estado = 'PRESUPUESTADO', fecha_estimada_entrega = ? WHERE id IN (?, ?)",
                hoy.plusDays(1), o7, o9);

        JsonNode d = dashboard(admin);

        // Counts: one GROUP BY, all keys present.
        assertThat(d.get("reparacionesPorEstado").size()).isEqualTo(EstadoReparacion.values().length);
        assertThat(d.at("/reparacionesPorEstado/COMPLETADO").asLong()).isEqualTo(1);
        assertThat(d.at("/reparacionesPorEstado/PRESUPUESTADO").asLong()).isEqualTo(2);
        assertThat(d.at("/reparacionesPorEstado/NO_REPARABLE").asLong()).isZero();
        assertThat(d.get("totalReparaciones").asLong()).isEqualTo(9);
        assertThat(d.get("equiposListos").asLong()).isEqualTo(2); // COMPLETADO + LISTO_SIN_REPARAR

        // Money.
        JsonNode dinero = d.get("dinero");
        assertThat(dinero.get("cobradoHoy").decimalValue()).isEqualByComparingTo("15000"); // 4000+8000+2000+1000, annulled out
        assertThat(dinero.get("cobradoMes").decimalValue()).isEqualByComparingTo("15000");   // 700 is last month
        assertThat(dinero.get("pendienteDeCobro").decimalValue()).isEqualByComparingTo("20300"); // 6000+5000+9300
        assertThat(dinero.get("ordenesConSaldo").asInt()).isEqualTo(3);
        assertThat(dinero.get("entregadasMes").asInt()).isEqualTo(2);
        assertThat(dinero.get("ticketPromedioMes").decimalValue()).isEqualByComparingTo("10000");

        // Workshop floor.
        JsonNode taller = d.get("taller");
        assertThat(taller.get("activas").asInt()).isEqualTo(6);       // o1 o2 o6 o7 o8 o9
        assertThat(taller.get("atrasadas").asInt()).isEqualTo(2);     // o6, o8 (o1/o2 are ready, not late)
        assertThat(taller.get("listosParaRetirar").asInt()).isEqualTo(2);
        assertThat(taller.get("listosDemorados").asInt()).isEqualTo(1); // o1 only
        assertThat(taller.get("diasDemora").asInt()).isEqualTo(7);
        assertThat(taller.get("presupuestosEsperando").asInt()).isEqualTo(1); // o7; o9 expired
        assertThat(taller.get("tiempoPromedioDias").decimalValue()).isEqualByComparingTo("3.0"); // (4+2)/2

        // Technicians.
        JsonNode delEmpleado = tecnico(d, userId);
        assertThat(delEmpleado.get("activas").asInt()).isEqualTo(2);        // o2, o6
        assertThat(delEmpleado.get("terminadasMes").asInt()).isEqualTo(2);  // o2, o4
        JsonNode delAdmin = tecnico(d, adminId);
        assertThat(delAdmin.get("activas").asInt()).isEqualTo(1);           // o8
        assertThat(delAdmin.get("terminadasMes").asInt()).isEqualTo(1);     // o3
        JsonNode sinAsignar = tecnico(d, null);
        assertThat(sinAsignar.get("nombre").asText()).isEqualTo("Sin asignar");
        assertThat(sinAsignar.get("activas").asInt()).isEqualTo(3);         // o1, o7, o9
        List<Integer> activas = new ArrayList<>();
        d.get("tecnicos").forEach(t -> activas.add(t.get("activas").asInt()));
        assertThat(activas).isSortedAccordingTo(java.util.Comparator.reverseOrder());

        // The employee gets the floor and technicians, never the money.
        JsonNode delUser = dashboard(user);
        assertThat(delUser.get("dinero").isNull()).isTrue();
        assertThat(delUser.at("/taller/activas").asInt()).isEqualTo(6);
        assertThat(delUser.get("tecnicos")).hasSize(3);
    }

    @Test
    void losNumerosNuevosNoSeMezclanEntreTalleres() throws Exception {
        String a = registrar("Taller Dash Iso A", "dash-iso-a@test.com");
        activarPro(a);
        String b = registrar("Taller Dash Iso B", "dash-iso-b@test.com");
        activarPro(b);
        long ordenA = orden(a, 6000);
        cobro(a, ordenA, 1000);
        estado(ordenA, EstadoReparacion.COMPLETADO, null, calendar.hoy().minusDays(1),
                calendar.hoy().minusDays(3), null, LocalDateTime.now().minusDays(9));

        JsonNode delB = dashboard(b);
        assertThat(delB.at("/dinero/cobradoHoy").asInt()).isZero();
        assertThat(delB.at("/dinero/pendienteDeCobro").asInt()).isZero();
        assertThat(delB.at("/taller/activas").asInt()).isZero();
        assertThat(delB.at("/taller/listosDemorados").asInt()).isZero();
        assertThat(delB.get("tecnicos")).isEmpty();

        JsonNode delA = dashboard(a);
        assertThat(delA.at("/dinero/pendienteDeCobro").decimalValue()).isEqualByComparingTo("5000");
        assertThat(delA.at("/taller/listosDemorados").asInt()).isEqualTo(1);
    }

    @Test
    void listosDemoradosSeCuentanDesdeQueEntraronAlEstadoNoDesdeLaUltimaEdicion() throws Exception {
        String admin = registrar("Taller Dash Desde", "dash-desde@test.com");
        activarPro(admin);
        long listoHaceDiez = orden(admin, 1000);
        long otroListoHaceDiez = orden(admin, 1000);
        long editadoHaceDiez = orden(admin, 1000);
        LocalDateTime ahora = LocalDateTime.now();
        // Ready for ten days, but edited this very minute: still late.
        jdbc.update("UPDATE reparaciones SET estado = 'COMPLETADO', estado_desde = ?, updated_at = ? WHERE id = ?",
                ahora.minusDays(10), ahora, listoHaceDiez);
        jdbc.update("UPDATE reparaciones SET estado = 'LISTO_SIN_REPARAR', estado_desde = ?, updated_at = ? WHERE id = ?",
                ahora.minusDays(8), ahora, otroListoHaceDiez);
        // Ready just now, but last touched ten days ago: not late.
        jdbc.update("UPDATE reparaciones SET estado = 'COMPLETADO', estado_desde = ?, updated_at = ? WHERE id = ?",
                ahora, ahora.minusDays(10), editadoHaceDiez);

        assertThat(dashboard(admin).at("/taller/listosDemorados").asInt()).isEqualTo(2);
    }
}
