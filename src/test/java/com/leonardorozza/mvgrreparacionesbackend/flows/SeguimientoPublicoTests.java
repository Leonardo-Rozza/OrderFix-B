package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Public tracking page contract: what a customer may see, answer and repeat. */
class SeguimientoPublicoTests extends IntegrationTestBase {

    @Autowired private JdbcTemplate jdbc;

    @Test
    void theFullResponseCarriesTheWorkshopPhoneAndOnlyPublicBudgetFields() throws Exception {
        Fixture f = fixture();
        JsonNode seg = node(mvc.perform(get("/api/seguimiento/" + f.code())).andExpect(status().isOk()));
        assertThat(seg.get("tallerTelefono").asText()).isEqualTo("1100000000");
        assertThat(seg.get("finalizada").asBoolean()).isFalse();
        assertThat(fieldNames(seg)).containsExactlyInAnyOrder("codigo", "estado", "marca", "modelo", "taller",
                "tallerTelefono", "fechaIngreso", "fechaEstimadaEntrega", "finalizada", "presupuesto");
        assertThat(fieldNames(seg.get("presupuesto"))).containsExactlyInAnyOrder("id", "estado", "tipo", "items",
                "total", "manoDeObraTotal", "repuestosTotal", "validezDias", "validoHasta", "vencido",
                "observaciones", "fechaRespuesta");
    }

    @Test
    void thePublicReadIsNeverCached() throws Exception {
        Fixture f = fixture();
        mvc.perform(get("/api/seguimiento/" + f.code())).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
        mvc.perform(get("/api/seguimiento/CODIGO-INEXISTENTE")).andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
    }

    @Test
    void theCodeIsTrimmedAndUpperCasedBeforeTheLookup() throws Exception {
        Fixture f = fixture();
        mvc.perform(get("/api/seguimiento/" + f.code().toLowerCase())).andExpect(status().isOk());
        mvc.perform(get("/api/seguimiento/ " + f.code().toLowerCase() + " ")).andExpect(status().isOk());
        answer(f, f.code().toLowerCase(), "aprobar", f.budgetId()).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ENTREGADO", "CANCELADO", "ABANDONADO"})
    void aRepairClosedForMoreThanThirtyDaysShowsOnlyTheFinishedNotice(String estado) throws Exception {
        Fixture f = fixture();
        close(f, estado, LocalDateTime.now().minusDays(31));
        JsonNode seg = node(mvc.perform(get("/api/seguimiento/" + f.code())).andExpect(status().isOk()));
        assertThat(fieldNames(seg)).containsExactlyInAnyOrder("codigo", "finalizada", "taller", "tallerTelefono");
        assertThat(seg.get("codigo").asText()).isEqualTo(f.code());
        assertThat(seg.get("finalizada").asBoolean()).isTrue();
        assertThat(seg.get("tallerTelefono").asText()).isEqualTo("1100000000");
        assertThat(seg.toString()).doesNotContain("Motorola", "G60");
        answer(f, f.code(), "aprobar", f.budgetId()).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT estado FROM presupuestos WHERE id = ?", String.class, f.budgetId()))
                .isEqualTo("PENDIENTE");
    }

    @Test
    void aRepairClosedForLessThanThirtyDaysStillShowsEverything() throws Exception {
        Fixture f = fixture();
        close(f, "ENTREGADO", LocalDateTime.now().minusDays(29));
        JsonNode seg = node(mvc.perform(get("/api/seguimiento/" + f.code())).andExpect(status().isOk()));
        assertThat(seg.get("marca").asText()).isEqualTo("Motorola");
        assertThat(seg.get("finalizada").asBoolean()).isFalse();
    }

    @Test
    void cancellingARepairStampsTheClosingMoment() throws Exception {
        Fixture f = fixture();
        assertThat(jdbc.queryForObject("SELECT cerrada_en FROM reparaciones WHERE id = ?", Object.class, f.repairId()))
                .isNull();
        authPatch("/api/reparaciones/" + f.repairId() + "/estado", f.token(),
                json(Map.of("estado", "CANCELADO", "precioFinal", 0))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT cerrada_en FROM reparaciones WHERE id = ?", Object.class, f.repairId()))
                .isNotNull();
    }

    @Test
    void theCustomerAnswerIsRecordedAsTheirsAndTheTitularIsEmailed() throws Exception {
        Fixture f = fixture();
        String before = emails.ultimoCuerpo(f.email());
        JsonNode answer = node(answer(f, f.code(), "aprobar", f.budgetId()).andExpect(status().isOk()));
        assertThat(fieldNames(answer)).doesNotContain("reparacionId", "createdAt");
        assertThat(answer.get("estado").asText()).isEqualTo("APROBADO");

        JsonNode workshopView = node(authGet("/api/reparaciones/" + f.repairId() + "/presupuestos", f.token())
                .andExpect(status().isOk())).get(0);
        assertThat(workshopView.get("respondidoPor").asText()).isEqualTo("CLIENTE");
        assertThat(workshopView.get("fechaRespuesta").isNull()).isFalse();

        String mail = org.springframework.web.util.HtmlUtils.htmlUnescape(emails.ultimoCuerpo(f.email()));
        assertThat(mail).isNotEqualTo(before).contains(f.code()).contains("aprobó").contains("Motorola G60")
                .contains("/reparaciones/" + f.repairId());
    }

    @Test
    void theCustomerRejectionIsAlsoEmailed() throws Exception {
        Fixture f = fixture();
        answer(f, f.code(), "rechazar", f.budgetId()).andExpect(status().isOk());
        assertThat(org.springframework.web.util.HtmlUtils.htmlUnescape(emails.ultimoCuerpo(f.email())))
                .contains(f.code()).contains("rechazó");
    }

    @Test
    void aWorkshopAnswerIsMarkedAsTheWorkshopsAndSendsNoEmail() throws Exception {
        Fixture f = fixture();
        String before = emails.ultimoCuerpo(f.email());
        authPost("/api/reparaciones/" + f.repairId() + "/presupuestos/" + f.budgetId() + "/aprobar", f.token(), "{}")
                .andExpect(status().isOk());
        JsonNode view = node(authGet("/api/reparaciones/" + f.repairId() + "/presupuestos", f.token())
                .andExpect(status().isOk())).get(0);
        assertThat(view.get("respondidoPor").asText()).isEqualTo("TALLER");
        assertThat(emails.ultimoCuerpo(f.email())).isEqualTo(before);
    }

    @Test
    void repeatingTheSameAnswerIsIdempotentAndTheOppositeOneIsRefused() throws Exception {
        Fixture f = fixture();
        answer(f, f.code(), "aprobar", f.budgetId()).andExpect(status().isOk());
        String mailAfterFirst = emails.ultimoCuerpo(f.email());
        LocalDateTime answeredAt = jdbc.queryForObject(
                "SELECT fecha_respuesta FROM presupuestos WHERE id = ?", LocalDateTime.class, f.budgetId());

        JsonNode repeated = node(answer(f, f.code(), "aprobar", f.budgetId()).andExpect(status().isOk()));
        assertThat(repeated.get("estado").asText()).isEqualTo("APROBADO");
        assertThat(emails.ultimoCuerpo(f.email())).isEqualTo(mailAfterFirst);
        assertThat(jdbc.queryForObject("SELECT fecha_respuesta FROM presupuestos WHERE id = ?",
                LocalDateTime.class, f.budgetId())).isEqualTo(answeredAt);

        JsonNode opposite = node(answer(f, f.code(), "rechazar", f.budgetId()).andExpect(status().isConflict()));
        assertThat(opposite.get("code").asText()).isEqualTo("PRESUPUESTO_YA_RESPONDIDO");
        assertThat(jdbc.queryForObject("SELECT estado FROM presupuestos WHERE id = ?", String.class, f.budgetId()))
                .isEqualTo("APROBADO");
    }

    @Test
    void aRepairThatCannotTakeTheAnswerRefusesItInsteadOfSkippingTheTransition() throws Exception {
        Fixture f = fixture();
        jdbc.update("UPDATE reparaciones SET estado = 'NO_REPARABLE' WHERE id = ?", f.repairId());
        String before = emails.ultimoCuerpo(f.email());
        JsonNode error = node(answer(f, f.code(), "aprobar", f.budgetId()).andExpect(status().isConflict()));
        assertThat(error.get("code").asText()).isEqualTo("PRESUPUESTO_NO_RESPONDIBLE");
        assertThat(error.get("message").asText()).isNotBlank();
        assertThat(jdbc.queryForObject("SELECT estado FROM presupuestos WHERE id = ?", String.class, f.budgetId()))
                .isEqualTo("PENDIENTE");
        assertThat(emails.ultimoCuerpo(f.email())).isEqualTo(before);
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private void close(Fixture f, String estado, LocalDateTime closedAt) {
        jdbc.update("UPDATE reparaciones SET estado = ?, cerrada_en = ? WHERE id = ?", estado, closedAt, f.repairId());
    }

    private ResultActions answer(Fixture f, String code, String action, long budgetId) throws Exception {
        return mvc.perform(post("/api/seguimiento/" + code + "/presupuesto/" + action)
                .contentType(APPLICATION_JSON).content(json(Map.of("presupuestoId", budgetId))));
    }

    private Fixture fixture() throws Exception {
        String unique = UUID.randomUUID().toString();
        String email = "seg-" + unique + "@test.com";
        String token = registrar("Taller Seg " + unique, email);
        JsonNode repair = node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", "Cliente", "clienteTelefono", "116004", "equipoMarca", "Motorola",
                "equipoModelo", "G60", "descripcionProblema", "No carga")))
                .andExpect(status().isCreated())).get("reparacion");
        long repairId = repair.get("id").asLong();
        long budgetId = idOf(authPost("/api/reparaciones/" + repairId + "/presupuestos", token,
                json(Map.of("items", List.of(Map.of("descripcion", "Pin", "cantidad", 1, "precioUnitario", 1000)))))
                .andExpect(status().isCreated()));
        return new Fixture(repairId, budgetId, repair.get("codigoSeguimiento").asText(), token, email);
    }

    private record Fixture(long repairId, long budgetId, String code, String token, String email) { }
}
