package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Email identity (one email, one account) and password limits for employees and registration. */
class UsuariosIdentidadTests extends IntegrationTestBase {

    private static final String PASSWORD_72_BYTES = "a".repeat(72);
    private static final String PASSWORD_73_BYTES = "a".repeat(73);
    // 37 two-byte characters: only 37 characters long but 74 bytes in UTF-8.
    private static final String PASSWORD_74_BYTES_37_CHARS = "ñ".repeat(37);

    @Autowired
    private JdbcTemplate jdbc;

    private ResultActions publicPost(String url, Object body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json(body)));
    }

    private Map<String, String> registro(String email, String password) {
        return Map.of("nombreTaller", "Taller", "telefonoTaller", "1155550000", "nombreAdmin", "Admin",
                "email", email, "password", password);
    }

    @Test
    void loginIgnoraMayusculasYEspaciosDelEmail() throws Exception {
        registrar("Taller Login Caso", "ana-caso@test.com");

        assertThat(login("  Ana-Caso@TEST.com ", "secret123")).isNotBlank();
    }

    @Test
    void registroGuardaElEmailEnMinusculasYSinEspacios() throws Exception {
        registrarSinVerificar("Taller Registro Caso", " Mixto-Reg@Test.COM ");

        assertThat(jdbc.queryForObject("SELECT email FROM users WHERE lower(email) = 'mixto-reg@test.com'",
                String.class)).isEqualTo("mixto-reg@test.com");
    }

    @Test
    void registroConEmailQueSoloDifiereEnMayusculasEsEmailEnUso() throws Exception {
        registrar("Taller Dup Caso", "dup-caso@test.com");

        JsonNode error = node(publicPost("/api/auth/register", registro("DUP-Caso@test.com", "secret123"))
                .andExpect(status().isBadRequest()));
        assertThat(error.get("code").asText()).isEqualTo("EMAIL_EN_USO");
    }

    @Test
    void empleadoConEmailQueSoloDifiereEnMayusculasEsEmailEnUso() throws Exception {
        String admin = registrar("Taller Empleado Caso", "titular-caso@test.com");
        activarPro(admin);
        authPost("/api/usuarios", admin, json(Map.of(
                "username", "Uno", "email", "empleado-caso@test.com", "password", "secret123")))
                .andExpect(status().isCreated());

        JsonNode error = node(authPost("/api/usuarios", admin, json(Map.of(
                "username", "Dos", "email", "Empleado-Caso@Test.com", "password", "secret123")))
                .andExpect(status().isBadRequest()));

        assertThat(error.get("code").asText()).isEqualTo("EMAIL_EN_USO");
        assertThat(error.get("message").asText()).isEqualTo("Ya existe una cuenta con ese email.");
    }

    @Test
    void empleadoSeGuardaConEmailEnMinusculasYPuedeIniciarSesionAsi() throws Exception {
        String admin = registrar("Taller Empleado Minus", "titular-minus@test.com");
        activarPro(admin);
        JsonNode creado = node(authPost("/api/usuarios", admin, json(Map.of(
                "username", "Uno", "email", " Empleado-Minus@Test.com ", "password", "secret123")))
                .andExpect(status().isCreated()));

        assertThat(creado.get("email").asText()).isEqualTo("empleado-minus@test.com");
        verificarEmail("empleado-minus@test.com");
        assertThat(login("EMPLEADO-minus@test.com", "secret123")).isNotBlank();
    }

    @Test
    void olvideYReenvioEncuentranLaCuentaSinImportarMayusculas() throws Exception {
        registrarSinVerificar("Taller Olvide Caso", "olvide-caso@test.com");

        publicPost("/api/auth/password/olvide", Map.of("email", "Olvide-CASO@test.com"))
                .andExpect(status().isOk());
        assertThat(emails.ultimoToken("olvide-caso@test.com")).isNotBlank();
    }

    @Test
    void passwordDe73BytesEnRegistroEs400ConCodigo() throws Exception {
        JsonNode error = node(publicPost("/api/auth/register", registro("larga-reg@test.com", PASSWORD_73_BYTES))
                .andExpect(status().isBadRequest()));

        assertThat(error.get("code").asText()).isEqualTo("PASSWORD_DEMASIADO_LARGA");
        assertThat(error.get("message").asText()).contains("72 caracteres");
    }

    @Test
    void passwordMultibyteSeMideEnBytesNoEnCaracteres() throws Exception {
        JsonNode error = node(publicPost("/api/auth/register",
                registro("larga-n@test.com", PASSWORD_74_BYTES_37_CHARS)).andExpect(status().isBadRequest()));

        assertThat(error.get("code").asText()).isEqualTo("PASSWORD_DEMASIADO_LARGA");
    }

    @Test
    void passwordDe72BytesFuncionaEnRegistroYLogin() throws Exception {
        publicPost("/api/auth/register", registro("exacta-reg@test.com", PASSWORD_72_BYTES))
                .andExpect(status().isCreated());
        verificarEmail("exacta-reg@test.com");

        assertThat(login("exacta-reg@test.com", PASSWORD_72_BYTES)).isNotBlank();
    }

    @Test
    void passwordDe73BytesAlCrearEmpleadoEs400ConCodigo() throws Exception {
        String admin = registrar("Taller Empleado Larga", "titular-larga@test.com");
        activarPro(admin);

        JsonNode error = node(authPost("/api/usuarios", admin, json(Map.of(
                "username", "Uno", "email", "empleado-larga@test.com", "password", PASSWORD_73_BYTES)))
                .andExpect(status().isBadRequest()));

        assertThat(error.get("code").asText()).isEqualTo("PASSWORD_DEMASIADO_LARGA");
    }

    @Test
    void passwordDe73BytesAlRestablecerEs400ConCodigo() throws Exception {
        JsonNode error = node(publicPost("/api/auth/password/reset",
                Map.of("token", "token-cualquiera", "nuevaPassword", PASSWORD_73_BYTES))
                .andExpect(status().isBadRequest()));

        assertThat(error.get("code").asText()).isEqualTo("PASSWORD_DEMASIADO_LARGA");
    }

    @Test
    void passwordCortaSigueSiendoErrorDeValidacionComun() throws Exception {
        JsonNode error = node(publicPost("/api/auth/password/reset",
                Map.of("token", "token-cualquiera", "nuevaPassword", "12345"))
                .andExpect(status().isBadRequest()));

        assertThat(error.get("code").asText()).isEqualTo("VALIDACION_FALLIDA");
    }

    @Test
    void desactivarAlEmpleadoRevocaSuTokenAunqueSeReactive() throws Exception {
        String admin = registrar("Taller Baja Token", "titular-baja@test.com");
        activarPro(admin);
        long empleadoId = idOf(authPost("/api/usuarios", admin, json(Map.of(
                "username", "Uno", "email", "empleado-baja@test.com", "password", "secret123")))
                .andExpect(status().isCreated()));
        verificarEmail("empleado-baja@test.com");
        String tokenViejo = login("empleado-baja@test.com", "secret123");
        authGet("/api/perfil", tokenViejo).andExpect(status().isOk());

        authPatch("/api/usuarios/" + empleadoId, admin, json(Map.of("active", false))).andExpect(status().isOk());
        authPatch("/api/usuarios/" + empleadoId, admin, json(Map.of("active", true))).andExpect(status().isOk());

        authGet("/api/perfil", tokenViejo).andExpect(status().is4xxClientError());
        assertThat(login("empleado-baja@test.com", "secret123")).isNotBlank();
    }
}
