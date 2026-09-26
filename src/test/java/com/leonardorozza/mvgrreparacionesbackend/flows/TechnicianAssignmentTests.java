package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TechnicianAssignmentTests extends IntegrationTestBase {
    private static final String REPAIRS = "/api/reparaciones";

    @Test
    void ownerCanCreateChangeAndRemoveActiveWorkshopAssignment() throws Exception {
        Fixture f = fixture();
        Map<String, Object> body = body(f);
        body.put("tecnicoId", f.technician());
        JsonNode created = node(authPost(REPAIRS, f.admin(), json(body)).andExpect(status().isCreated()));
        assertThat(created.path("tecnicoId").asLong()).isEqualTo(f.technician());
        long ownerId = node(authGet("/api/usuarios", f.admin()).andExpect(status().isOk()))
                .findValues("id").stream().mapToLong(JsonNode::asLong)
                .filter(id -> id != f.technician() && id != f.workerId()).findFirst().orElseThrow();
        body.put("tecnicoId", ownerId);
        assertThat(node(authPut(REPAIRS + "/" + created.path("id").asLong(), f.admin(), json(body))
                .andExpect(status().isOk())).path("tecnicoId").asLong()).isEqualTo(ownerId);
        body.put("tecnicoId", null);
        assertThat(node(authPut(REPAIRS + "/" + created.path("id").asLong(), f.admin(), json(body))
                .andExpect(status().isOk())).path("tecnicoId").isNull()).isTrue();
    }

    @Test
    void workerCannotAssignOnCreateAndNoRepairIsPersisted() throws Exception {
        Fixture f = fixture();
        long before = repairCount(f.admin());
        Map<String, Object> body = body(f);
        body.put("tecnicoId", f.technician());
        authPost(REPAIRS, f.worker(), json(body)).andExpect(status().isForbidden());
        assertThat(repairCount(f.admin())).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(strings = {"assign", "replace", "remove"})
    void workerCannotChangeAssignmentAndRejectedUpdateIsAtomic(String operation) throws Exception {
        Fixture f = fixture();
        if (!operation.equals("assign")) assign(f, f.technician());
        JsonNode before = current(f);
        Map<String, Object> body = body(f);
        body.put("descripcionProblema", "This update must roll back");
        body.put("precioEstimado", 12345);
        body.put("tecnicoId", operation.equals("remove") ? null : f.workerId());
        authPut(url(f), f.worker(), json(body)).andExpect(status().isForbidden());
        assertThat(current(f)).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void historicalInactiveAssignmentSurvivesOmissionAndSameIdForWorker(boolean explicitSameId) throws Exception {
        Fixture f = fixture();
        assign(f, f.technician());
        deactivate(f.admin(), f.technician());
        Map<String, Object> body = body(f);
        body.put("descripcionProblema", "Updated diagnosis");
        if (explicitSameId) body.put("tecnicoId", f.technician());
        JsonNode updated = node(authPut(url(f), f.worker(), json(body)).andExpect(status().isOk()));
        assertThat(updated.path("tecnicoId").asLong()).isEqualTo(f.technician());
        assertThat(updated.path("descripcionProblema").asText()).isEqualTo("Updated diagnosis");
        assertThat(current(f).path("tecnicoId").asLong()).isEqualTo(f.technician());
    }

    @Test
    void ownerOmissionPreservesHistoricalInactiveAssignment() throws Exception {
        Fixture f = fixture();
        assign(f, f.technician());
        deactivate(f.admin(), f.technician());
        assertThat(node(authPut(url(f), f.admin(), json(body(f))).andExpect(status().isOk()))
                .path("tecnicoId").asLong()).isEqualTo(f.technician());
    }

    @Test
    void workerCanCreateUnassignedAndExplicitNullIsAnUnassignedNoOp() throws Exception {
        Fixture f = fixture();
        Map<String, Object> body = body(f);
        JsonNode created = node(authPost(REPAIRS, f.worker(), json(body)).andExpect(status().isCreated()));
        assertThat(created.path("tecnicoId").isNull()).isTrue();
        body.put("tecnicoId", null);
        assertThat(node(authPut(url(f), f.worker(), json(body)).andExpect(status().isOk()))
                .path("tecnicoId").isNull()).isTrue();
        assertThat(node(authPost(REPAIRS, f.worker(), json(body)).andExpect(status().isCreated()))
                .path("tecnicoId").isNull()).isTrue();
    }

    @Test
    void ownerCannotDistinguishForeignMissingAndInactiveTargetsOrPartiallyUpdate() throws Exception {
        Fixture f = fixture();
        String foreignAdmin = registrar("Foreign assignment", uniqueEmail());
        activarPro(foreignAdmin);
        long foreignId = employee(foreignAdmin, uniqueEmail());
        deactivate(f.admin(), f.technician());
        JsonNode before = current(f);
        long count = repairCount(f.admin());
        List<String> messages = new ArrayList<>();
        for (long id : new long[]{foreignId, Long.MAX_VALUE, f.technician()}) {
            Map<String, Object> body = body(f);
            body.put("tecnicoId", id);
            body.put("descripcionProblema", "Rejected diagnosis");
            body.put("precioEstimado", 12345);
            JsonNode rejectedUpdate = node(authPut(url(f), f.admin(), json(body))
                    .andExpect(status().isNotFound()));
            JsonNode rejectedCreate = node(authPost(REPAIRS, f.admin(), json(body))
                    .andExpect(status().isNotFound()));
            messages.add(rejectedUpdate.path("message").asText());
            messages.add(rejectedCreate.path("message").asText());
            assertThat(current(f)).isEqualTo(before);
            assertThat(repairCount(f.admin())).isEqualTo(count);
        }
        assertThat(messages).allSatisfy(message -> assertThat(message).isNotBlank());
        assertThat(messages.stream().distinct()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void clientCannotOverrideInternalPresenceTracking(boolean spoofBeforeId) throws Exception {
        Fixture f = fixture();
        JsonNode before = current(f);
        Map<String, Object> body = body(f);
        if (spoofBeforeId) body.put("tecnicoIdPresent", false);
        body.put("tecnicoId", f.technician());
        if (!spoofBeforeId) body.put("tecnicoIdPresent", false);
        authPut(url(f), f.worker(), json(body)).andExpect(status().isForbidden());
        assertThat(current(f)).isEqualTo(before);
        body.remove("tecnicoId");
        body.put("tecnicoIdPresent", true);
        assign(f, f.technician());
        assertThat(node(authPut(url(f), f.worker(), json(body)).andExpect(status().isOk()))
                .path("tecnicoId").asLong()).isEqualTo(f.technician());
    }

    protected Fixture fixture() throws Exception {
        String admin = registrar("Assignment workshop", uniqueEmail());
        activarPro(admin);
        String workerEmail = uniqueEmail();
        long workerId = employee(admin, workerEmail);
        String worker = login(workerEmail, "secret123");
        long technician = employee(admin, uniqueEmail());
        JsonNode intake = node(authPost(REPAIRS + "/ingreso-rapido", admin, json(Map.of(
                "clienteNombre", "Assignment client", "clienteTelefono", "1122334455",
                "equipoMarca", "Test", "equipoModelo", "Device", "descripcionProblema", "Original diagnosis")))
                .andExpect(status().isCreated()));
        return new Fixture(admin, worker, workerId, technician, intake.path("equipoId").asLong(),
                intake.at("/reparacion/id").asLong());
    }

    private long employee(String admin, String email) throws Exception {
        long id = idOf(authPost("/api/usuarios", admin, json(Map.of(
                "username", "Technician", "email", email, "password", "secret123")))
                .andExpect(status().isCreated()));
        verificarEmail(email);
        return id;
    }

    private void deactivate(String admin, long id) throws Exception {
        authPatch("/api/usuarios/" + id, admin, json(Map.of("active", false))).andExpect(status().isOk());
    }

    private void assign(Fixture f, long id) throws Exception {
        Map<String, Object> body = body(f);
        body.put("tecnicoId", id);
        authPut(url(f), f.admin(), json(body)).andExpect(status().isOk());
    }

    protected Map<String, Object> body(Fixture f) {
        return new LinkedHashMap<>(Map.of("equipoId", f.equipment(), "descripcionProblema", "Original diagnosis"));
    }

    protected JsonNode current(Fixture f) throws Exception {
        return node(authGet(url(f), f.admin()).andExpect(status().isOk()));
    }

    private long repairCount(String token) throws Exception {
        return node(authGet(REPAIRS, token).andExpect(status().isOk())).at("/page/totalElements").asLong();
    }

    protected String url(Fixture f) { return REPAIRS + "/" + f.repair(); }
    private String uniqueEmail() { return "assignment-" + UUID.randomUUID() + "@test.com"; }
    protected record Fixture(String admin, String worker, long workerId, long technician, long equipment, long repair) { }
}
