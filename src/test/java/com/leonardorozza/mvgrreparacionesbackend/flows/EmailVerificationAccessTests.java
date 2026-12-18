package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class EmailVerificationAccessTests extends IntegrationTestBase {
    @Test void newOwnerHasOnlyPreviewUntilTheActualEmailLinkIsConfirmed() throws Exception {
        String email = "pending-owner-" + UUID.randomUUID() + "@test.com";
        String token = registrarSinVerificar("Pending workshop", email);
        authGet("/api/perfil", token).andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.emailVerificado").value(false));
        for (String path : new String[]{"/api/clientes", "/api/equipos", "/api/reparaciones", "/api/dashboard",
                "/api/usuarios", "/api/taller/datos-cobro", "/api/export/excel", "/api/cuenta/cierre"}) {
            authGet(path, token).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("EMAIL_NO_VERIFICADO"))
                    .andExpect(header().string("Cache-Control", "private, no-store"));
        }
        String cliente = json(Map.of("nombre", "Not created", "apellido", "Pending", "telefono", "112233"));
        authPost("/api/clientes", token, cliente).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NO_VERIFICADO"));
        authPost("/api/pagos/suscripcion", token, "{}").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NO_VERIFICADO"));
        verificarEmail(email);
        authGet("/api/perfil", token).andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.emailVerificado").value(true));
        authGet("/api/clientes", token).andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
        authPost("/api/clientes", token, cliente).andExpect(status().isOk());
    }

    @Test void newEmployeeReceivesARealVerificationLinkAndCannotOperateUntilConfirmed() throws Exception {
        String suffix = UUID.randomUUID().toString();
        String ownerEmail = "employee-owner-" + suffix + "@test.com";
        String owner = registrar("Employee workshop", ownerEmail);
        activarPro(owner);
        String email = "pending-employee-" + suffix + "@test.com";
        long employeeId = idOf(authPost("/api/usuarios", owner, json(Map.of(
                "username", "Employee", "email", email, "password", "secret123", "emailVerificado", true)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.emailVerificado").value(false)));
        assertEmployeeStates(owner, employeeId, true, false);
        updateActivationWithoutChangingVerification(owner, employeeId, false, false);
        updateActivationWithoutChangingVerification(owner, employeeId, true, false);
        assertThat(emails.ultimoToken(email)).isNotBlank();
        String employee = login(email, "secret123");
        authGet("/api/perfil", employee).andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.emailVerificado").value(false));
        authGet("/api/clientes", employee).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NO_VERIFICADO"));
        authGet("/api/suscripcion", employee).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NO_VERIFICADO"));
        authPost("/api/pagos/suscripcion/cancelar", employee).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NO_VERIFICADO"));
        verificarEmail(email);
        assertEmployeeStates(owner, employeeId, true, true);
        updateActivationWithoutChangingVerification(owner, employeeId, false, true);
        updateActivationWithoutChangingVerification(owner, employeeId, true, true);
        // Deactivation ended the old session for good; reactivating needs a fresh sign-in.
        authGet("/api/perfil", employee).andExpect(status().is4xxClientError());
        employee = login(email, "secret123");
        authGet("/api/perfil", employee).andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.emailVerificado").value(true));
        authGet("/api/clientes", employee).andExpect(status().isOk());
        authGet("/api/usuarios", employee).andExpect(status().isForbidden());
        authGet("/api/perfil", owner).andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.emailVerificado").value(true));
    }

    @Test void confirmingAnotherAccountDoesNotUnlockTheOpenSession() throws Exception {
        String suffix = UUID.randomUUID().toString();
        String first = registrarSinVerificar("First pending", "first-" + suffix + "@test.com");
        String secondEmail = "second-" + suffix + "@test.com";
        String second = registrarSinVerificar("Second pending", secondEmail);
        authPost("/api/auth/verificar-email", first, json(Map.of("token", emails.ultimoToken(secondEmail))))
                .andExpect(status().isOk());
        authGet("/api/perfil", first).andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.emailVerificado").value(false));
        authGet("/api/clientes", first).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NO_VERIFICADO"));
        authGet("/api/perfil", second).andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.emailVerificado").value(true));
        authGet("/api/clientes", second).andExpect(status().isOk());
    }

    @Test void unverifiedOwnerCanReadAndCancelExistingPlanWithoutAccessingCheckout() throws Exception {
        String owner = registrarSinVerificar("Historical owner", "historical-" + UUID.randomUUID() + "@test.com");
        activarPro(owner); // Coherent paid state has a bound provider ID; MP remains disabled.
        JsonNode before = node(authGet("/api/suscripcion", owner).andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("PRO")));
        // Authorization permits this request, but unavailable provider confirmation cannot promise cancellation.
        authPost("/api/pagos/suscripcion/cancelar", owner).andExpect(status().isBadGateway());
        JsonNode after = node(authGet("/api/suscripcion", owner).andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("PRO")));
        assertThat(after.get("accesoProHasta")).isEqualTo(before.get("accesoProHasta"));
        assertThat(after.get("renovacionCancelada").asBoolean()).isFalse();
        authPost("/api/pagos/suscripcion", owner, "{}").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NO_VERIFICADO"));
        authGet("/api/perfil", owner).andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.emailVerificado").value(false));
    }
    private void updateActivationWithoutChangingVerification(
            String owner, long id, boolean active, boolean verified) throws Exception {
        authPatch("/api/usuarios/" + id, owner, json(Map.of(
                "active", active, "emailVerificado", !verified)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(active))
                .andExpect(jsonPath("$.emailVerificado").value(verified));
        assertEmployeeStates(owner, id, active, verified);
    }

    private void assertEmployeeStates(String owner, long id, boolean active, boolean verified) throws Exception {
        authGet("/api/usuarios/" + id, owner).andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(active))
                .andExpect(jsonPath("$.emailVerificado").value(verified));
        authGet("/api/usuarios", owner).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + id + ")].active").value(org.hamcrest.Matchers.contains(active)))
                .andExpect(jsonPath("$[?(@.id == " + id + ")].emailVerificado")
                        .value(org.hamcrest.Matchers.contains(verified)));
    }

}
