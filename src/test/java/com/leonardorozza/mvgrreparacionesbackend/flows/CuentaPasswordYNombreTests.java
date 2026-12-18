package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A signed-in user edits their own display name and password. */
class CuentaPasswordYNombreTests extends IntegrationTestBase {

    private Map<String, String> cambio(String actual, String nueva) {
        return Map.of("passwordActual", actual, "nuevaPassword", nueva);
    }

    @Test
    void cualquieraEditaSuPropioNombre() throws Exception {
        String admin = registrar("Taller Nombre Propio", "nombre-propio@test.com");

        JsonNode perfil = node(authPatch("/api/perfil", admin, json(Map.of("username", "  Ana Nueva  ")))
                .andExpect(status().isOk()));

        assertThat(perfil.get("usuario").get("username").asText()).isEqualTo("Ana Nueva");
        assertThat(node(authGet("/api/perfil", admin).andExpect(status().isOk()))
                .get("usuario").get("username").asText()).isEqualTo("Ana Nueva");
    }

    @Test
    void unEmpleadoTambienEditaSuNombreSinTocarElDeOtros() throws Exception {
        String admin = registrar("Taller Nombre Empleado", "titular-nombre-emp@test.com");
        activarPro(admin);
        authPost("/api/usuarios", admin, json(Map.of("username", "Emp", "email", "emp-nombre@test.com")))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/auth/invitacion/aceptar").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("token", emails.ultimoToken("emp-nombre@test.com"), "nuevaPassword", "secret123"))))
                .andExpect(status().isOk());
        String empleado = login("emp-nombre@test.com", "secret123");

        authPatch("/api/perfil", empleado, json(Map.of("username", "Emp Nuevo"))).andExpect(status().isOk());

        assertThat(node(authGet("/api/perfil", admin).andExpect(status().isOk()))
                .get("usuario").get("username").asText()).isEqualTo("Admin");
    }

    @Test
    void elNombreNoPuedeEstarVacioNiPasarDe50() throws Exception {
        String admin = registrar("Taller Nombre Reglas", "nombre-reglas@test.com");

        authPatch("/api/perfil", admin, json(Map.of("username", "   "))).andExpect(status().isBadRequest());
        authPatch("/api/perfil", admin, json(Map.of("username", "x".repeat(51)))).andExpect(status().isBadRequest());
        authPatch("/api/perfil", admin, json(Map.of("username", "x".repeat(50)))).andExpect(status().isOk());
    }

    @Test
    void editarElNombreRequiereSesion() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/perfil")
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("username", "X"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void cambiarLaPasswordDevuelveSesionNuevaYCierraLaVieja() throws Exception {
        String vieja = registrar("Taller Pass Ok", "pass-ok@test.com");

        JsonNode sesion = node(authPost("/api/cuenta/password", vieja, json(cambio("secret123", "otra-clave-1")))
                .andExpect(status().isOk()));
        String nueva = sesion.get("token").asText();

        assertThat(nueva).isNotBlank().isNotEqualTo(vieja);
        assertThat(sesion.get("type").asText()).isEqualTo("Bearer");
        authGet("/api/perfil", nueva).andExpect(status().isOk());
        authGet("/api/perfil", vieja).andExpect(status().is4xxClientError());
        assertThat(login("pass-ok@test.com", "otra-clave-1")).isNotBlank();
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("email", "pass-ok@test.com", "password", "secret123"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void conLaPasswordActualIncorrectaEs400YLaSesionSigueViva() throws Exception {
        String sesion = registrar("Taller Pass Mal", "pass-mal@test.com");

        JsonNode error = node(authPost("/api/cuenta/password", sesion, json(cambio("no-es-esa", "otra-clave-1")))
                .andExpect(status().isBadRequest()));

        assertThat(error.get("code").asText()).isEqualTo("PASSWORD_ACTUAL_INCORRECTA");
        authGet("/api/perfil", sesion).andExpect(status().isOk());
        assertThat(login("pass-mal@test.com", "secret123")).isNotBlank();
    }

    @Test
    void laPasswordActualMuyLargaTambienEsIncorrectaNoUn500() throws Exception {
        String sesion = registrar("Taller Pass Larga Act", "pass-larga-act@test.com");

        JsonNode error = node(authPost("/api/cuenta/password", sesion,
                json(cambio("a".repeat(200), "otra-clave-1"))).andExpect(status().isBadRequest()));

        assertThat(error.get("code").asText()).isEqualTo("PASSWORD_ACTUAL_INCORRECTA");
    }

    @Test
    void laPasswordNuevaSigueLas6a72Bytes() throws Exception {
        String sesion = registrar("Taller Pass Reglas", "pass-reglas@test.com");

        assertThat(node(authPost("/api/cuenta/password", sesion, json(cambio("secret123", "a".repeat(73))))
                .andExpect(status().isBadRequest())).get("code").asText()).isEqualTo("PASSWORD_DEMASIADO_LARGA");
        assertThat(node(authPost("/api/cuenta/password", sesion, json(cambio("secret123", "12345")))
                .andExpect(status().isBadRequest())).get("code").asText()).isEqualTo("VALIDACION_FALLIDA");
        authPost("/api/cuenta/password", sesion, json(cambio("secret123", "a".repeat(72))))
                .andExpect(status().isOk());
    }

    @Test
    void cambiarLaPasswordRequiereSesion() throws Exception {
        mvc.perform(post("/api/cuenta/password").contentType(MediaType.APPLICATION_JSON)
                .content(json(cambio("secret123", "otra-clave-1")))).andExpect(status().isForbidden());
    }
}
