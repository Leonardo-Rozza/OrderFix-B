package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Customer notices: who still has to be told, recording it, undoing it and the pickup reminder. */
class AvisosClienteTests extends IntegrationTestBase {

    private static final AtomicInteger PHONES = new AtomicInteger(10_000_000 + (int) (Math.random() * 80_000_000));

    @Autowired private JdbcTemplate jdbc;
    @Autowired private BusinessCalendar calendar;

    private record Fx(String admin, String employee, String other) { }

    private Fx fixture() throws Exception {
        String u = UUID.randomUUID().toString();
        String admin = registrar("Taller Avisos " + u, "av-" + u + "@test.com");
        activarPro(admin);
        String email = "emp-" + u + "@test.com";
        authPost("/api/usuarios", admin, json(Map.of(
                "username", "Empleado", "email", email, "password", "secret123"))).andExpect(status().isCreated());
        verificarEmail(email);
        String other = registrar("Taller Otro " + u, "otro-" + u + "@test.com");
        activarPro(other);
        return new Fx(admin, login(email, "secret123"), other);
    }

    private long orden(String token) throws Exception {
        return node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", "Pia", "clienteApellido", "Gomez", "clienteTelefono", "11" + PHONES.incrementAndGet(),
                "equipoMarca", "Motorola", "equipoModelo", "G60", "descripcionProblema", "no carga",
                "precioEstimado", 15000))).andExpect(status().isCreated())).at("/reparacion/id").asLong();
    }

    private long ordenEn(String token, EstadoReparacion estado, LocalDateTime desde) throws Exception {
        long id = orden(token);
        poner(id, estado, desde);
        return id;
    }

    private void poner(long id, EstadoReparacion estado, LocalDateTime desde) {
        jdbc.update("UPDATE reparaciones SET estado = ?, estado_desde = ? WHERE id = ?", estado.name(), desde, id);
    }

    /** A notice written straight into the table so it can have any age. */
    private void avisoViejo(long reparacionId, EstadoReparacion estado, String canal, LocalDateTime creado) {
        Long taller = jdbc.queryForObject("SELECT taller_id FROM reparaciones WHERE id = ?", Long.class, reparacionId);
        jdbc.update("INSERT INTO reparacion_avisos (taller_id, reparacion_id, estado, canal, created_at) VALUES (?, ?, ?, ?, ?)",
                taller, reparacionId, estado.name(), canal, creado);
    }

    private ResultActions registrar(String token, long id, String canal) throws Exception {
        return authPost("/api/reparaciones/" + id + "/avisos", token, json(Map.of("canal", canal)));
    }

    private JsonNode pendientes(String token) throws Exception {
        return node(authGet("/api/reparaciones/avisos-pendientes", token).andExpect(status().isOk()));
    }

    private static JsonNode fila(JsonNode page, long reparacionId) {
        for (JsonNode f : page.get("content")) {
            if (f.get("reparacionId").asLong() == reparacionId) {
                return f;
            }
        }
        return null;
    }

    private JsonNode detalle(String token, long id) throws Exception {
        return node(authGet("/api/reparaciones/" + id, token).andExpect(status().isOk()));
    }

    private LocalDateTime hace(int dias) {
        return LocalDateTime.now().minusDays(dias);
    }

    // ------------------------------------------------------------------ which orders need a notice

    @Test
    void onlyThePendingStatesAreListedAndTheListHasNoMoneyAndOldestWaitComesFirst() throws Exception {
        Fx f = fixture();
        long presupuestada = ordenEn(f.admin(), EstadoReparacion.PRESUPUESTADO, hace(2));
        long adicional = ordenEn(f.admin(), EstadoReparacion.ESPERANDO_ADICIONAL, hace(5));
        long completada = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(1));
        long sinReparar = ordenEn(f.admin(), EstadoReparacion.LISTO_SIN_REPARAR, hace(3));
        for (EstadoReparacion e : EstadoReparacion.values()) {
            if (!List.of("PRESUPUESTADO", "ESPERANDO_ADICIONAL", "COMPLETADO", "LISTO_SIN_REPARAR").contains(e.name())) {
                ordenEn(f.admin(), e, hace(9));
            }
        }

        JsonNode page = pendientes(f.admin());

        assertThat(page.at("/page/totalElements").asInt()).isEqualTo(4);
        List<Long> orden = new ArrayList<>();
        page.get("content").forEach(n -> orden.add(n.get("reparacionId").asLong()));
        assertThat(orden).containsExactly(adicional, sinReparar, presupuestada, completada); // oldest wait first

        JsonNode row = fila(page, adicional);
        assertThat(row.get("numeroOrden").asText()).startsWith("ORD-");
        assertThat(row.get("cliente").asText()).isEqualTo("Pia Gomez");
        assertThat(row.get("telefono").asText()).startsWith("11");
        assertThat(row.get("equipo").asText()).isEqualTo("Motorola G60");
        assertThat(row.get("estado").asText()).isEqualTo("ESPERANDO_ADICIONAL");
        assertThat(row.get("motivo").asText()).isEqualTo("SIN_AVISAR");
        assertThat(row.get("desde").asText()).startsWith(hace(5).toLocalDate().toString());
        assertThat(row.get("ultimoAviso").isNull()).isTrue();
        // Nothing about money, whoever asks.
        assertThat(page.toString()).doesNotContainIgnoringCase("precio").doesNotContainIgnoringCase("saldo")
                .doesNotContainIgnoringCase("total\":").doesNotContainIgnoringCase("monto");
    }

    @Test
    void aPhoneWithNoDigitsIsListedWithoutPhone() throws Exception {
        Fx f = fixture();
        long id = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(1));
        jdbc.update("UPDATE clientes SET telefono = 's/n' WHERE id = (SELECT e.cliente_id FROM equipos e JOIN reparaciones r ON r.equipo_id = e.id WHERE r.id = ?)", id);

        assertThat(fila(pendientes(f.admin()), id).get("telefono").isNull()).isTrue();
    }

    @Test
    void theListIsPagedWithAStableOrder() throws Exception {
        Fx f = fixture();
        LocalDateTime mismoMomento = hace(2);
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            ids.add(ordenEn(f.admin(), EstadoReparacion.PRESUPUESTADO, mismoMomento)); // ties break by id
        }

        JsonNode first = node(authGet("/api/reparaciones/avisos-pendientes?page=0&size=2", f.admin()).andExpect(status().isOk()));
        JsonNode second = node(authGet("/api/reparaciones/avisos-pendientes?page=1&size=2", f.admin()).andExpect(status().isOk()));

        assertThat(first.at("/page/totalElements").asInt()).isEqualTo(3);
        assertThat(first.at("/page/totalPages").asInt()).isEqualTo(2);
        assertThat(first.get("content")).hasSize(2);
        assertThat(second.get("content")).hasSize(1);
        assertThat(first.at("/content/0/reparacionId").asLong()).isEqualTo(ids.get(0));
        assertThat(first.at("/content/1/reparacionId").asLong()).isEqualTo(ids.get(1));
        assertThat(second.at("/content/0/reparacionId").asLong()).isEqualTo(ids.get(2));
        // A page size beyond the cap is clamped, never rejected.
        assertThat(node(authGet("/api/reparaciones/avisos-pendientes?size=5000", f.admin()).andExpect(status().isOk()))
                .at("/page/size").asInt()).isEqualTo(100);
    }

    @Test
    void recordingANoticeTakesTheOrderOffTheListWithoutTouchingTheOrder() throws Exception {
        Fx f = fixture();
        long id = ordenEn(f.admin(), EstadoReparacion.PRESUPUESTADO, hace(1));
        Timestamp actualizada = jdbc.queryForObject("SELECT updated_at FROM reparaciones WHERE id = ?", Timestamp.class, id);

        JsonNode res = node(registrar(f.admin(), id, "WHATSAPP").andExpect(status().isCreated()));

        assertThat(res.at("/aviso/id").asLong()).isPositive();
        assertThat(res.at("/aviso/estado").asText()).isEqualTo("PRESUPUESTADO");
        assertThat(res.at("/aviso/canal").asText()).isEqualTo("WHATSAPP");
        assertThat(res.at("/aviso/fecha").asText()).startsWith(LocalDateTime.now().toLocalDate().toString());
        assertThat(res.at("/aviso/usuario").asText()).isEqualTo("Admin");
        assertThat(res.at("/whatsapp/url").asText()).startsWith("https://wa.me/549").contains("?text=");
        assertThat(res.at("/whatsapp/telefono").asText()).startsWith("549");
        assertThat(res.at("/whatsapp/mensaje").asText()).contains("Pia").contains("Motorola G60")
                .contains("tenemos el presupuesto y esperamos tu respuesta");
        assertThat(res.at("/whatsapp/linkSeguimiento").asText()).contains("/seguimiento/");

        assertThat(fila(pendientes(f.admin()), id)).isNull();
        assertThat(jdbc.queryForObject("SELECT updated_at FROM reparaciones WHERE id = ?", Timestamp.class, id))
                .isEqualTo(actualizada); // notices live in their own table
        JsonNode ultimo = detalle(f.admin(), id).get("ultimoAviso");
        assertThat(ultimo.get("id").asLong()).isEqualTo(res.at("/aviso/id").asLong());
        assertThat(ultimo.get("canal").asText()).isEqualTo("WHATSAPP");
        assertThat(ultimo.get("usuario").asText()).isEqualTo("Admin");
    }

    @Test
    void theDetailHasNoLastNoticeUntilOneIsRecorded() throws Exception {
        Fx f = fixture();
        long id = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(1));

        assertThat(detalle(f.admin(), id).get("ultimoAviso").isNull()).isTrue();
    }

    @Test
    void theMessageSpeaksAboutTheStateTheNoticeIsStoredWith() throws Exception {
        Fx f = fixture();
        long completada = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(1));
        long sinReparar = ordenEn(f.admin(), EstadoReparacion.LISTO_SIN_REPARAR, hace(1));
        long adicional = ordenEn(f.admin(), EstadoReparacion.ESPERANDO_ADICIONAL, hace(1));

        JsonNode a = node(registrar(f.admin(), completada, "WHATSAPP").andExpect(status().isCreated()));
        JsonNode b = node(registrar(f.admin(), sinReparar, "WHATSAPP").andExpect(status().isCreated()));
        JsonNode c = node(registrar(f.admin(), adicional, "WHATSAPP").andExpect(status().isCreated()));

        assertThat(a.at("/aviso/estado").asText()).isEqualTo("COMPLETADO");
        assertThat(a.at("/whatsapp/mensaje").asText()).contains("ya está reparado y lo podés retirar");
        assertThat(b.at("/whatsapp/mensaje").asText()).contains("se devuelve sin reparar y ya lo podés retirar");
        assertThat(c.at("/whatsapp/mensaje").asText()).contains("necesitamos tu aprobación");
    }

    @Test
    void aManualNoticeNeedsNoPhoneAndBuildsNoLink() throws Exception {
        Fx f = fixture();
        long id = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(1));
        jdbc.update("UPDATE clientes SET telefono = 's/n' WHERE id = (SELECT e.cliente_id FROM equipos e JOIN reparaciones r ON r.equipo_id = e.id WHERE r.id = ?)", id);

        JsonNode res = node(registrar(f.admin(), id, "MANUAL").andExpect(status().isCreated()));

        assertThat(res.get("whatsapp").isNull()).isTrue();
        assertThat(res.at("/aviso/canal").asText()).isEqualTo("MANUAL");
        assertThat(fila(pendientes(f.admin()), id)).isNull();
    }

    @Test
    void whatsappWithoutAPhoneIsRefusedAndRecordsNothing() throws Exception {
        Fx f = fixture();
        long id = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(1));
        jdbc.update("UPDATE clientes SET telefono = 's/n' WHERE id = (SELECT e.cliente_id FROM equipos e JOIN reparaciones r ON r.equipo_id = e.id WHERE r.id = ?)", id);

        registrar(f.admin(), id, "WHATSAPP").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLIENTE_SIN_TELEFONO"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM reparacion_avisos WHERE reparacion_id = ?", Integer.class, id)).isZero();
        assertThat(fila(pendientes(f.admin()), id)).isNotNull();
    }

    @Test
    void theEmailChannelAndUnknownChannelsAreRefusedFromAClient() throws Exception {
        Fx f = fixture();
        long id = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(1));

        registrar(f.admin(), id, "EMAIL").andExpect(status().isBadRequest());
        registrar(f.admin(), id, "SMS").andExpect(status().isBadRequest());
        authPost("/api/reparaciones/" + id + "/avisos", f.admin(), "{}").andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reparacion_avisos WHERE reparacion_id = ?", Integer.class, id)).isZero();
    }

    @Test
    void aNoticeCanBeRecordedInAClosedStateButNeverListsThere() throws Exception {
        Fx f = fixture();
        long id = ordenEn(f.admin(), EstadoReparacion.ENTREGADO, hace(1));

        JsonNode res = node(registrar(f.admin(), id, "WHATSAPP").andExpect(status().isCreated()));

        assertThat(res.at("/aviso/estado").asText()).isEqualTo("ENTREGADO");
        assertThat(res.at("/whatsapp/mensaje").asText()).contains("Gracias por confiar");
        assertThat(fila(pendientes(f.admin()), id)).isNull();
    }

    // ------------------------------------------------------------------ undo

    @Test
    void undoingPutsTheOrderBackOnTheListAndRepeatingItIsNotFound() throws Exception {
        Fx f = fixture();
        long id = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(1));
        long aviso = node(registrar(f.admin(), id, "WHATSAPP").andExpect(status().isCreated())).at("/aviso/id").asLong();
        assertThat(fila(pendientes(f.admin()), id)).isNull();

        authDelete("/api/reparaciones/" + id + "/avisos/" + aviso, f.admin()).andExpect(status().isNoContent());

        assertThat(fila(pendientes(f.admin()), id).get("motivo").asText()).isEqualTo("SIN_AVISAR");
        assertThat(detalle(f.admin(), id).get("ultimoAviso").isNull()).isTrue();
        authDelete("/api/reparaciones/" + id + "/avisos/" + aviso, f.admin()).andExpect(status().isNotFound());
    }

    @Test
    void aNoticeOfAnotherOrderOrAnotherWorkshopCannotBeUndone() throws Exception {
        Fx f = fixture();
        long mia = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(1));
        long otraMia = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(1));
        long ajena = ordenEn(f.other(), EstadoReparacion.COMPLETADO, hace(1));
        long avisoMio = node(registrar(f.admin(), mia, "MANUAL").andExpect(status().isCreated())).at("/aviso/id").asLong();
        long avisoAjeno = node(registrar(f.other(), ajena, "MANUAL").andExpect(status().isCreated())).at("/aviso/id").asLong();

        authDelete("/api/reparaciones/" + otraMia + "/avisos/" + avisoMio, f.admin()).andExpect(status().isNotFound());
        authDelete("/api/reparaciones/" + mia + "/avisos/" + avisoAjeno, f.admin()).andExpect(status().isNotFound());
        authDelete("/api/reparaciones/" + ajena + "/avisos/" + avisoAjeno, f.admin()).andExpect(status().isNotFound());
        authDelete("/api/reparaciones/" + mia + "/avisos/999999999", f.admin()).andExpect(status().isNotFound());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM reparacion_avisos WHERE id IN (?, ?)", Integer.class,
                avisoMio, avisoAjeno)).isEqualTo(2);
    }

    @Test
    void anEmailNoticeCannotBeUndone() throws Exception {
        Fx f = fixture();
        long id = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(1));
        avisoViejo(id, EstadoReparacion.COMPLETADO, "EMAIL", LocalDateTime.now());
        long email = jdbc.queryForObject("SELECT id FROM reparacion_avisos WHERE reparacion_id = ?", Long.class, id);

        authDelete("/api/reparaciones/" + id + "/avisos/" + email, f.admin()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AVISO_NO_REVERSIBLE"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM reparacion_avisos WHERE id = ?", Integer.class, email)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ the rules of "since entering the state"

    @Test
    void theReadyEmailAlreadySentCountsAsTheNotice() throws Exception {
        Fx f = fixture();
        long id = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(2));
        avisoViejo(id, EstadoReparacion.COMPLETADO, "EMAIL", hace(1));

        assertThat(fila(pendientes(f.admin()), id)).isNull();
        assertThat(detalle(f.admin(), id).at("/ultimoAviso/canal").asText()).isEqualTo("EMAIL");
    }

    @Test
    void aNoticeFromBeforeTheOrderEnteredItsStateDoesNotCount() throws Exception {
        Fx f = fixture();
        long id = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(1));
        avisoViejo(id, EstadoReparacion.COMPLETADO, "WHATSAPP", hace(3)); // an earlier visit to the same state
        avisoViejo(id, EstadoReparacion.PRESUPUESTADO, "WHATSAPP", LocalDateTime.now()); // another state

        assertThat(fila(pendientes(f.admin()), id).get("motivo").asText()).isEqualTo("SIN_AVISAR");
    }

    @Test
    void reEnteringAStateStartsTheNoticeOverAgain() throws Exception {
        Fx f = fixture();
        long id = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(4));
        registrar(f.admin(), id, "WHATSAPP").andExpect(status().isCreated());
        assertThat(fila(pendientes(f.admin()), id)).isNull();

        authPatch("/api/reparaciones/" + id + "/estado", f.admin(), json(Map.of("estado", "EN_PROCESO"))).andExpect(status().isOk());
        authPatch("/api/reparaciones/" + id + "/estado", f.admin(), json(Map.of("estado", "COMPLETADO"))).andExpect(status().isOk());

        JsonNode row = fila(pendientes(f.admin()), id);
        assertThat(row.get("motivo").asText()).isEqualTo("SIN_AVISAR");
        assertThat(row.get("ultimoAviso").isNull()).isTrue();
        assertThat(LocalDateTime.parse(row.get("desde").asText())).isAfter(hace(1));
        assertThat(detalle(f.admin(), id).get("ultimoAviso").isNull()).isTrue();
    }

    @Test
    void settingTheSameStateAgainDoesNotMoveTheWait() throws Exception {
        Fx f = fixture();
        long id = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(4));
        registrar(f.admin(), id, "WHATSAPP").andExpect(status().isCreated());

        authPatch("/api/reparaciones/" + id + "/estado", f.admin(), json(Map.of("estado", "COMPLETADO"))).andExpect(status().isOk());

        assertThat(fila(pendientes(f.admin()), id)).isNull();
        assertThat(jdbc.queryForObject("SELECT estado_desde FROM reparaciones WHERE id = ?", Timestamp.class, id).toLocalDateTime())
                .isBefore(hace(3));
    }

    @Test
    void aNewBudgetOnAnOrderAlreadyWaitingRestartsTheWait() throws Exception {
        Fx f = fixture();
        long id = orden(f.admin());
        presupuesto(f.admin(), id);
        poner(id, EstadoReparacion.PRESUPUESTADO, hace(3));
        registrar(f.admin(), id, "WHATSAPP").andExpect(status().isCreated());
        assertThat(fila(pendientes(f.admin()), id)).isNull();

        presupuesto(f.admin(), id); // the customer has not seen this one

        JsonNode row = fila(pendientes(f.admin()), id);
        assertThat(row.get("motivo").asText()).isEqualTo("SIN_AVISAR");
        assertThat(LocalDateTime.parse(row.get("desde").asText())).isAfter(hace(1));
    }

    @Test
    void theFirstBudgetPutsTheOrderOnTheListFromThatMoment() throws Exception {
        Fx f = fixture();
        long id = orden(f.admin());
        assertThat(fila(pendientes(f.admin()), id)).isNull();

        presupuesto(f.admin(), id);

        JsonNode row = fila(pendientes(f.admin()), id);
        assertThat(row.get("estado").asText()).isEqualTo("PRESUPUESTADO");
        assertThat(LocalDateTime.parse(row.get("desde").asText())).isAfter(hace(1));
    }

    private void presupuesto(String token, long id) throws Exception {
        authPost("/api/reparaciones/" + id + "/presupuestos", token, json(Map.of("items", List.of(
                Map.of("descripcion", "Mano de obra", "cantidad", 1, "precioUnitario", 3000)))))
                .andExpect(status().isCreated());
    }

    // ------------------------------------------------------------------ the pickup reminder

    @Test
    void aReadyOrderWhoseLastNoticeIsSevenBusinessDaysOldNeedsAReminder() throws Exception {
        Fx f = fixture();
        LocalDateTime corte = calendar.inicioDelDia(calendar.hoy().minusDays(7));
        long exacto = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, corte.minusDays(10));
        long unSegundoDespues = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, corte.minusDays(10));
        long unSegundoAntes = ordenEn(f.admin(), EstadoReparacion.LISTO_SIN_REPARAR, corte.minusDays(10));
        avisoViejo(exacto, EstadoReparacion.COMPLETADO, "WHATSAPP", corte);
        avisoViejo(unSegundoDespues, EstadoReparacion.COMPLETADO, "WHATSAPP", corte.plusSeconds(1));
        avisoViejo(unSegundoAntes, EstadoReparacion.LISTO_SIN_REPARAR, "MANUAL", corte.minusSeconds(1));

        JsonNode page = pendientes(f.admin());

        assertThat(fila(page, exacto).get("motivo").asText()).isEqualTo("RECORDAR_RETIRO");
        assertThat(fila(page, unSegundoAntes).get("motivo").asText()).isEqualTo("RECORDAR_RETIRO");
        assertThat(fila(page, unSegundoDespues)).isNull();
        assertThat(LocalDateTime.parse(fila(page, exacto).get("ultimoAviso").asText())).isEqualTo(corte);
    }

    @Test
    void aWaitingBudgetIsNeverReminded() throws Exception {
        Fx f = fixture();
        long id = ordenEn(f.admin(), EstadoReparacion.PRESUPUESTADO, hace(30));
        avisoViejo(id, EstadoReparacion.PRESUPUESTADO, "WHATSAPP", hace(20));

        assertThat(fila(pendientes(f.admin()), id)).isNull();
    }

    @Test
    void theReminderUsesItsOwnWordingAndRestartsTheSevenDays() throws Exception {
        Fx f = fixture();
        long completada = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(20));
        long sinReparar = ordenEn(f.admin(), EstadoReparacion.LISTO_SIN_REPARAR, hace(20));
        avisoViejo(completada, EstadoReparacion.COMPLETADO, "WHATSAPP", hace(10));
        avisoViejo(sinReparar, EstadoReparacion.LISTO_SIN_REPARAR, "WHATSAPP", hace(10));

        JsonNode a = node(registrar(f.admin(), completada, "WHATSAPP").andExpect(status().isCreated()));
        JsonNode b = node(registrar(f.admin(), sinReparar, "WHATSAPP").andExpect(status().isCreated()));

        assertThat(a.at("/whatsapp/mensaje").asText()).contains("sigue listo para que lo retires")
                .doesNotContain("lo podés retirar").contains("Pia").contains("Motorola G60");
        assertThat(b.at("/whatsapp/mensaje").asText()).contains("sigue listo para que lo retires").contains("sin reparar");
        JsonNode page = pendientes(f.admin());
        assertThat(fila(page, completada)).isNull(); // recording the reminder restarts the seven days
        assertThat(fila(page, sinReparar)).isNull();
    }

    @Test
    void notifyingAgainBeforeTheSevenDaysIsNotAReminder() throws Exception {
        Fx f = fixture();
        long id = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(6));
        avisoViejo(id, EstadoReparacion.COMPLETADO, "MANUAL", hace(6));

        JsonNode otraVez = node(registrar(f.admin(), id, "WHATSAPP").andExpect(status().isCreated()));

        assertThat(otraVez.at("/whatsapp/mensaje").asText()).contains("lo podés retirar").doesNotContain("sigue listo");
    }

    // ------------------------------------------------------------------ access

    @Test
    void anEmployeeSeesAndRecordsNoticesLikeTheOwner() throws Exception {
        Fx f = fixture();
        long id = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(1));

        assertThat(fila(pendientes(f.employee()), id)).isNotNull();
        JsonNode res = node(registrar(f.employee(), id, "WHATSAPP").andExpect(status().isCreated()));
        assertThat(res.at("/aviso/usuario").asText()).isEqualTo("Empleado");
        assertThat(fila(pendientes(f.admin()), id)).isNull();
        authDelete("/api/reparaciones/" + id + "/avisos/" + res.at("/aviso/id").asLong(), f.employee())
                .andExpect(status().isNoContent());
    }

    @Test
    void anotherWorkshopsOrderIsNotFoundAndNeverListed() throws Exception {
        Fx f = fixture();
        long ajena = ordenEn(f.other(), EstadoReparacion.COMPLETADO, hace(1));

        registrar(f.admin(), ajena, "WHATSAPP").andExpect(status().isNotFound());
        registrar(f.admin(), 999999999L, "MANUAL").andExpect(status().isNotFound());
        assertThat(pendientes(f.admin()).at("/page/totalElements").asInt()).isZero();
        assertThat(pendientes(f.other()).at("/page/totalElements").asInt()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reparacion_avisos WHERE reparacion_id = ?", Integer.class, ajena)).isZero();
    }

    @Test
    void theEndpointsNeedAuthentication() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/reparaciones/avisos-pendientes"))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ dashboard

    @Test
    void theDashboardCountIsTheSizeOfTheList() throws Exception {
        Fx f = fixture();
        assertThat(node(authGet("/api/dashboard", f.admin()).andExpect(status().isOk())).at("/taller/avisosPendientes").asInt()).isZero();
        ordenEn(f.admin(), EstadoReparacion.PRESUPUESTADO, hace(1));
        ordenEn(f.admin(), EstadoReparacion.ESPERANDO_ADICIONAL, hace(1));
        long avisada = ordenEn(f.admin(), EstadoReparacion.COMPLETADO, hace(1));
        long vieja = ordenEn(f.admin(), EstadoReparacion.LISTO_SIN_REPARAR, hace(30));
        avisoViejo(vieja, EstadoReparacion.LISTO_SIN_REPARAR, "WHATSAPP", hace(9));
        ordenEn(f.admin(), EstadoReparacion.EN_PROCESO, hace(1));
        ordenEn(f.other(), EstadoReparacion.COMPLETADO, hace(1));
        registrar(f.admin(), avisada, "MANUAL").andExpect(status().isCreated());

        int total = pendientes(f.admin()).at("/page/totalElements").asInt();

        assertThat(total).isEqualTo(3);
        assertThat(node(authGet("/api/dashboard", f.admin()).andExpect(status().isOk())).at("/taller/avisosPendientes").asInt()).isEqualTo(total);
        assertThat(node(authGet("/api/dashboard", f.employee()).andExpect(status().isOk())).at("/taller/avisosPendientes").asInt()).isEqualTo(total);
    }
}
