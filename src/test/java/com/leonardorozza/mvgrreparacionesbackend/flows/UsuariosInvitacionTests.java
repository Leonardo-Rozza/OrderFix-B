package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Employees join by email invitation: the ADMIN enters name and email, the employee chooses the password. */
class UsuariosInvitacionTests extends IntegrationTestBase {

    @Autowired
    private JdbcTemplate jdbc;

    private ResultActions aceptar(String token, String password) throws Exception {
        return mvc.perform(post("/api/auth/invitacion/aceptar").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("token", token, "nuevaPassword", password))));
    }

    private String adminPro(String taller, String email) throws Exception {
        String admin = registrar(taller, email);
        activarPro(admin);
        return admin;
    }

    private long invitar(String admin, String nombre, String email) throws Exception {
        return idOf(authPost("/api/usuarios", admin, json(Map.of("username", nombre, "email", email)))
                .andExpect(status().isCreated()));
    }

    @Test
    void crearSinPasswordDejaAlEmpleadoPendienteYLeMandaLaInvitacion() throws Exception {
        String admin = adminPro("Taller Inv Alta", "titular-inv-alta@test.com");

        JsonNode creado = node(authPost("/api/usuarios", admin, json(Map.of(
                "username", "Nuevo", "email", " Nuevo-Inv@Test.com ")))
                .andExpect(status().isCreated()));

        assertThat(creado.get("email").asText()).isEqualTo("nuevo-inv@test.com");
        assertThat(creado.get("emailVerificado").asBoolean()).isFalse();
        assertThat(emails.ultimoToken("nuevo-inv@test.com")).isNotBlank();
        assertThat(emails.ultimoCuerpo("nuevo-inv@test.com")).contains("/invitacion?token=");
    }

    @Test
    void elEmpleadoPendienteNoPuedeIniciarSesionAntesDeAceptar() throws Exception {
        String admin = adminPro("Taller Inv Pend", "titular-inv-pend@test.com");
        invitar(admin, "Pend", "pend-inv@test.com");

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("email", "pend-inv@test.com", "password", "secret123"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aceptarLaInvitacionFijaLaPasswordVerificaElEmailYPermiteEntrar() throws Exception {
        String admin = adminPro("Taller Inv Acepta", "titular-inv-acepta@test.com");
        long id = invitar(admin, "Acepta", "acepta-inv@test.com");

        aceptar(emails.ultimoToken("acepta-inv@test.com"), "mi-clave-nueva").andExpect(status().isOk());

        assertThat(login("acepta-inv@test.com", "mi-clave-nueva")).isNotBlank();
        JsonNode usuario = node(authGet("/api/usuarios/" + id, admin).andExpect(status().isOk()));
        assertThat(usuario.get("emailVerificado").asBoolean()).isTrue();
    }

    @Test
    void laInvitacionSeUsaUnaSolaVez() throws Exception {
        String admin = adminPro("Taller Inv Una", "titular-inv-una@test.com");
        invitar(admin, "Una", "una-inv@test.com");
        String token = emails.ultimoToken("una-inv@test.com");
        aceptar(token, "primera-clave").andExpect(status().isOk());

        JsonNode error = node(aceptar(token, "segunda-clave").andExpect(status().isBadRequest()));

        assertThat(error.get("code").asText()).isEqualTo("INVITACION_INVALIDA");
        assertThat(login("una-inv@test.com", "primera-clave")).isNotBlank();
    }

    @Test
    void tokenDesconocidoEsInvitacionInvalida() throws Exception {
        JsonNode error = node(aceptar("token-que-no-existe", "secret123").andExpect(status().isBadRequest()));

        assertThat(error.get("code").asText()).isEqualTo("INVITACION_INVALIDA");
    }

    @Test
    void invitacionVencidaEsInvitacionInvalida() throws Exception {
        String admin = adminPro("Taller Inv Vence", "titular-inv-vence@test.com");
        invitar(admin, "Vence", "vence-inv@test.com");
        jdbc.update("UPDATE auth_tokens SET expira_en = ? WHERE user_id = (SELECT id FROM users WHERE email = ?)",
                Timestamp.valueOf(LocalDateTime.now().minusMinutes(1)), "vence-inv@test.com");

        JsonNode error = node(aceptar(emails.ultimoToken("vence-inv@test.com"), "secret123")
                .andExpect(status().isBadRequest()));

        assertThat(error.get("code").asText()).isEqualTo("INVITACION_INVALIDA");
    }

    @Test
    void laInvitacionVale7DiasPorDefecto() throws Exception {
        String admin = adminPro("Taller Inv Dias", "titular-inv-dias@test.com");
        invitar(admin, "Dias", "dias-inv@test.com");

        LocalDateTime vence = jdbc.queryForObject(
                "SELECT expira_en FROM auth_tokens WHERE user_id = (SELECT id FROM users WHERE email = ?)",
                LocalDateTime.class, "dias-inv@test.com");

        assertThat(Duration.between(LocalDateTime.now(), vence).toHours()).isBetween(166L, 168L);
    }

    @Test
    void laPasswordDeLaInvitacionSigueLasReglasDeLargo() throws Exception {
        String admin = adminPro("Taller Inv Largo", "titular-inv-largo@test.com");
        invitar(admin, "Largo", "largo-inv@test.com");
        String token = emails.ultimoToken("largo-inv@test.com");

        assertThat(node(aceptar(token, "a".repeat(73)).andExpect(status().isBadRequest())).get("code").asText())
                .isEqualTo("PASSWORD_DEMASIADO_LARGA");
        assertThat(node(aceptar(token, "12345").andExpect(status().isBadRequest())).get("code").asText())
                .isEqualTo("VALIDACION_FALLIDA");
        aceptar(token, "a".repeat(72)).andExpect(status().isOk());
    }

    @Test
    void unTokenDeInvitacionNoSirveParaVerificarNiParaRestablecer() throws Exception {
        String admin = adminPro("Taller Inv Tipo", "titular-inv-tipo@test.com");
        invitar(admin, "Tipo", "tipo-inv@test.com");
        String token = emails.ultimoToken("tipo-inv@test.com");

        mvc.perform(post("/api/auth/verificar-email").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("token", token)))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/auth/password/reset").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("token", token, "nuevaPassword", "secret123")))).andExpect(status().isBadRequest());
    }

    @Test
    void reenviarInvalidaLaInvitacionAnterior() throws Exception {
        String admin = adminPro("Taller Inv Reenvio", "titular-inv-reenvio@test.com");
        long id = invitar(admin, "Reenvio", "reenvio-inv@test.com");
        String vieja = emails.ultimoToken("reenvio-inv@test.com");

        authPost("/api/usuarios/" + id + "/invitacion", admin).andExpect(status().isOk());
        String nueva = emails.ultimoToken("reenvio-inv@test.com");

        assertThat(nueva).isNotEqualTo(vieja);
        assertThat(node(aceptar(vieja, "secret123").andExpect(status().isBadRequest())).get("code").asText())
                .isEqualTo("INVITACION_INVALIDA");
        aceptar(nueva, "secret123").andExpect(status().isOk());
    }

    @Test
    void noSeReenviaAUnEmpleadoQueYaEntro() throws Exception {
        String admin = adminPro("Taller Inv Ya", "titular-inv-ya@test.com");
        long id = invitar(admin, "Ya", "ya-inv@test.com");
        aceptar(emails.ultimoToken("ya-inv@test.com"), "secret123").andExpect(status().isOk());

        JsonNode error = node(authPost("/api/usuarios/" + id + "/invitacion", admin)
                .andExpect(status().isBadRequest()));

        assertThat(error.get("code").asText()).isEqualTo("USUARIO_NO_PENDIENTE");
    }

    @Test
    void noSeReenviaAUnEmpleadoDesactivado() throws Exception {
        String admin = adminPro("Taller Inv Inact", "titular-inv-inact@test.com");
        long id = invitar(admin, "Inact", "inact-inv@test.com");
        authPatch("/api/usuarios/" + id, admin, json(Map.of("active", false))).andExpect(status().isOk());

        JsonNode error = node(authPost("/api/usuarios/" + id + "/invitacion", admin)
                .andExpect(status().isBadRequest()));

        assertThat(error.get("code").asText()).isEqualTo("USUARIO_INACTIVO");
    }

    @Test
    void reenviarSoloLoHaceElAdminDeEseTaller() throws Exception {
        String admin = adminPro("Taller Inv Dueno", "titular-inv-dueno@test.com");
        String otroAdmin = adminPro("Taller Inv Ajeno", "titular-inv-ajeno@test.com");
        long id = invitar(admin, "Mio", "mio-inv@test.com");

        authPost("/api/usuarios/" + id + "/invitacion", otroAdmin).andExpect(status().isNotFound());

        aceptar(emails.ultimoToken("mio-inv@test.com"), "secret123").andExpect(status().isOk());
        String empleado = login("mio-inv@test.com", "secret123");
        authPost("/api/usuarios/" + id + "/invitacion", empleado).andExpect(status().isForbidden());
    }

    @Test
    void corregirElEmailPendienteMandaOtraInvitacionYMataLaVieja() throws Exception {
        String admin = adminPro("Taller Inv Corrige", "titular-inv-corrige@test.com");
        long id = invitar(admin, "Corrige", "mal-escrito-inv@test.com");
        String vieja = emails.ultimoToken("mal-escrito-inv@test.com");

        JsonNode actualizado = node(authPatch("/api/usuarios/" + id, admin,
                json(Map.of("email", " Bien-Escrito-Inv@Test.com "))).andExpect(status().isOk()));

        assertThat(actualizado.get("email").asText()).isEqualTo("bien-escrito-inv@test.com");
        String nueva = emails.ultimoToken("bien-escrito-inv@test.com");
        assertThat(nueva).isNotBlank();
        assertThat(node(aceptar(vieja, "secret123").andExpect(status().isBadRequest())).get("code").asText())
                .isEqualTo("INVITACION_INVALIDA");
        aceptar(nueva, "secret123").andExpect(status().isOk());
        assertThat(login("bien-escrito-inv@test.com", "secret123")).isNotBlank();
    }

    @Test
    void corregirElEmailAUnoEnUsoEsEmailEnUso() throws Exception {
        String admin = adminPro("Taller Inv Uso", "titular-inv-uso@test.com");
        long id = invitar(admin, "Uso", "uso-inv@test.com");

        JsonNode error = node(authPatch("/api/usuarios/" + id, admin,
                json(Map.of("email", "TITULAR-inv-uso@test.com"))).andExpect(status().isBadRequest()));

        assertThat(error.get("code").asText()).isEqualTo("EMAIL_EN_USO");
    }

    @Test
    void elEmailYaNoSeCorrigeCuandoElEmpleadoEntro() throws Exception {
        String admin = adminPro("Taller Inv Fijo", "titular-inv-fijo@test.com");
        long id = invitar(admin, "Fijo", "fijo-inv@test.com");
        aceptar(emails.ultimoToken("fijo-inv@test.com"), "secret123").andExpect(status().isOk());

        JsonNode error = node(authPatch("/api/usuarios/" + id, admin,
                json(Map.of("email", "otro-inv@test.com"))).andExpect(status().isBadRequest()));

        assertThat(error.get("code").asText()).isEqualTo("EMAIL_NO_EDITABLE");
    }

    @Test
    void elNombreSeEditaEnCualquierEmpleado() throws Exception {
        String admin = adminPro("Taller Inv Nombre", "titular-inv-nombre@test.com");
        long id = invitar(admin, "Viejo", "nombre-inv@test.com");
        aceptar(emails.ultimoToken("nombre-inv@test.com"), "secret123").andExpect(status().isOk());

        JsonNode actualizado = node(authPatch("/api/usuarios/" + id, admin,
                json(Map.of("username", "  Nombre Nuevo  "))).andExpect(status().isOk()));

        assertThat(actualizado.get("username").asText()).isEqualTo("Nombre Nuevo");
        authPatch("/api/usuarios/" + id, admin, json(Map.of("username", "x".repeat(51))))
                .andExpect(status().isBadRequest());
        authPatch("/api/usuarios/" + id, admin, json(Map.of("username", "   ")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void otroTallerNoEditaNombreNiEmailDeMiEmpleado() throws Exception {
        String admin = adminPro("Taller Inv Mio2", "titular-inv-mio2@test.com");
        String otroAdmin = adminPro("Taller Inv Otro2", "titular-inv-otro2@test.com");
        long id = invitar(admin, "Mio", "mio2-inv@test.com");

        authPatch("/api/usuarios/" + id, otroAdmin, json(Map.of("username", "Hack"))).andExpect(status().isNotFound());
        authPatch("/api/usuarios/" + id, otroAdmin, json(Map.of("email", "hack@test.com"))).andExpect(status().isNotFound());
    }

    @Test
    void elAdminNoPuedeIntercambiarElEmailDeSuPropiaCuenta() throws Exception {
        String admin = adminPro("Taller Inv Propio", "titular-inv-propio@test.com");
        long adminId = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class,
                "titular-inv-propio@test.com");

        authPatch("/api/usuarios/" + adminId, admin, json(Map.of("email", "otro-propio@test.com")))
                .andExpect(status().isBadRequest());
    }
}
