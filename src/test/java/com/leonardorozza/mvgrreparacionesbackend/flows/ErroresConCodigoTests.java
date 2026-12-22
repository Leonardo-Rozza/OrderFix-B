package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** F7: todo error de Reparaciones, Clientes y Equipos lleva un código estable. */
class ErroresConCodigoTests extends IntegrationTestBase {

    @org.springframework.beans.factory.annotation.Value("${plan.free.max-reparaciones-mes}")
    private int freeCap;

    private JsonNode error(org.springframework.test.web.servlet.ResultActions r, int status, String code) throws Exception {
        JsonNode body = node(r.andExpect(status().is(status)));
        assertThat(body.get("code").asText()).isEqualTo(code);
        assertThat(body.get("message").asText()).isNotBlank();
        return body;
    }

    private JsonNode ingreso(String t, String tel) throws Exception {
        return node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", tel,
                "equipoMarca", "M", "equipoModelo", "X", "descripcionProblema", "z")))
                .andExpect(status().isCreated()));
    }

    @Test
    void noEncontradosTienenCodigoPorRecurso() throws Exception {
        String t = registrar("Taller Codigos", "codigos@test.com");

        error(authGet("/api/reparaciones/999999", t), 404, "REPARACION_NO_ENCONTRADA");
        error(authPatch("/api/reparaciones/999999/estado", t, json(Map.of("estado", "EN_PROCESO"))), 404, "REPARACION_NO_ENCONTRADA");
        error(authPut("/api/reparaciones/999999", t, json(Map.of("equipoId", 1, "descripcionProblema", "x"))), 404, "REPARACION_NO_ENCONTRADA");
        error(authDelete("/api/reparaciones/999999", t), 404, "REPARACION_NO_ENCONTRADA");
        error(authGet("/api/reparaciones/999999/whatsapp", t), 404, "REPARACION_NO_ENCONTRADA");
        error(authPost("/api/reparaciones/999999/garantia", t, json(Map.of("descripcionProblema", "x"))), 404, "REPARACION_NO_ENCONTRADA");

        error(authGet("/api/clientes/999999", t), 404, "CLIENTE_NO_ENCONTRADO");
        error(authPut("/api/clientes/999999", t, json(Map.of("nombre", "A", "apellido", "B", "telefono", "1155500301"))), 404, "CLIENTE_NO_ENCONTRADO");
        error(authDelete("/api/clientes/999999", t), 404, "CLIENTE_NO_ENCONTRADO");

        error(authGet("/api/equipos/999999", t), 404, "EQUIPO_NO_ENCONTRADO");
        error(authDelete("/api/equipos/999999", t), 404, "EQUIPO_NO_ENCONTRADO");
        error(authGet("/api/reparaciones/equipo/999999", t), 404, "EQUIPO_NO_ENCONTRADO");
        error(authPost("/api/reparaciones", t, json(Map.of("equipoId", 999999, "descripcionProblema", "x"))), 404, "EQUIPO_NO_ENCONTRADO");
        error(authPost("/api/equipos", t, json(Map.of("marca", "M", "modelo", "X", "clienteId", 999999))), 404, "CLIENTE_NO_ENCONTRADO");
    }

    @Test
    void unRecursoDeOtroTallerSeVeComoInexistenteConElMismoCodigo() throws Exception {
        String a = registrar("Taller Cod A", "cod-a@test.com");
        String b = registrar("Taller Cod B", "cod-b@test.com");
        JsonNode ir = ingreso(a, "1155500302");

        error(authGet("/api/reparaciones/" + ir.at("/reparacion/id").asLong(), b), 404, "REPARACION_NO_ENCONTRADA");
        error(authGet("/api/clientes/" + ir.get("clienteId").asLong(), b), 404, "CLIENTE_NO_ENCONTRADO");
        error(authGet("/api/equipos/" + ir.get("equipoId").asLong(), b), 404, "EQUIPO_NO_ENCONTRADO");
    }

    @Test
    void lasBajasConDependenciasSon409ConCodigo() throws Exception {
        String t = registrar("Taller Bajas", "bajas@test.com");
        JsonNode ir = ingreso(t, "1155500303");

        error(authDelete("/api/clientes/" + ir.get("clienteId").asLong(), t), 409, "CLIENTE_CON_EQUIPOS");
        error(authDelete("/api/equipos/" + ir.get("equipoId").asLong(), t), 409, "EQUIPO_CON_REPARACIONES");
        error(authPatch("/api/reparaciones/" + ir.at("/reparacion/id").asLong() + "/estado", t,
                json(Map.of("estado", "ENTREGADO"))), 409, "TRANSICION_INVALIDA");
    }

    @Test
    void telefonoDuplicadoDeUnClienteTieneCodigo() throws Exception {
        String t = registrar("Taller Dup", "dup@test.com");
        Map<String, Object> cliente = Map.of("nombre", "A", "apellido", "B", "telefono", "1155500304");
        authPost("/api/clientes", t, json(cliente)).andExpect(status().isOk());
        error(authPost("/api/clientes", t, json(cliente)), 409, "CLIENTE_TELEFONO_DUPLICADO");
    }

    @Test
    void unEmailDuplicadoSeInformaComoDuplicadoYNoComoOtraCosa() throws Exception {
        String t = registrar("Taller Email", "email-dup@test.com");
        authPost("/api/clientes", t, json(Map.of("nombre", "A", "apellido", "B", "telefono", "1155500305",
                "email", "mismo@test.com"))).andExpect(status().isOk());
        long otro = idOf(authPost("/api/clientes", t, json(Map.of("nombre", "C", "apellido", "D",
                "telefono", "1155500306"))).andExpect(status().isOk()));

        // Emails are compared ignoring case by the service, before the unique index is reached.
        error(authPut("/api/clientes/" + otro, t, json(Map.of("nombre", "C", "apellido", "D",
                "telefono", "1155500306", "email", "MISMO@test.com"))), 409, "CLIENTE_EMAIL_DUPLICADO");
    }

    @Test
    void laValidacionDelBordeIndicaCadaCampo() throws Exception {
        String t = registrar("Taller Validacion", "validacion@test.com");
        JsonNode body = error(authPost("/api/clientes", t, json(Map.of("nombre", "", "apellido", "B", "telefono", "abc"))),
                400, "VALIDACION_FALLIDA");
        assertThat(body.at("/details/campos").has("nombre")).isTrue();
        assertThat(body.at("/details/campos").has("telefono")).isTrue();
        assertThat(body.at("/details/campos").has("apellido")).isFalse();
        assertThat(body.get("message").asText()).contains("telefono");
    }

    @Test
    void malformedRequestsAnswer400InsteadOfAnInternalError() throws Exception {
        String t = registrar("Taller Raro", "raro@test.com");
        long r = ingreso(t, "1155500390").at("/reparacion/id").asLong();

        error(authGet("/api/reparaciones/estado", t), 400, "PARAMETRO_INVALIDO");
        error(authGet("/api/reparaciones/estado?estado=", t), 400, "PARAMETRO_INVALIDO");
        error(authGet("/api/clientes/ ", t), 400, "PARAMETRO_INVALIDO");
        error(authGet("/api/clientes?page=2147483647&size=2000", t), 400, "PAGINA_INVALIDA");
        error(authGet("/api/clientes?sort=id;drop", t), 400, "ORDEN_INVALIDO");
        error(authGet("/api/caja?desde=2026-01-01&hasta=+999999999-12-31", t), 400, "FECHA_INVALIDA");
        error(authPost("/api/reparaciones/" + r + "/presupuestos", t, "{\"items\":[null]}"), 400, "VALIDACION_FALLIDA");
    }

    @Test
    void aWarrantyOverTenYearsIsRejectedBeforeItBlocksTheDelivery() throws Exception {
        String t = registrar("Taller Garantia", "garantia-larga@test.com");
        long equipo = ingreso(t, "1155500391").get("equipoId").asLong();

        error(authPost("/api/reparaciones", t, json(Map.of("equipoId", equipo, "descripcionProblema", "x",
                "garantiaDias", 3651))), 400, "VALIDACION_FALLIDA");
        authPost("/api/reparaciones", t, json(Map.of("equipoId", equipo, "descripcionProblema", "x",
                "garantiaDias", 3650))).andExpect(status().isCreated());
        error(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of("clienteNombre", "B",
                "clienteTelefono", "1155500392", "equipoMarca", "M", "equipoModelo", "X",
                "descripcionProblema", "x", "garantiaDias", 3651))), 400, "VALIDACION_FALLIDA");
    }

    @Test
    void parametrosYCuerposInvalidosTienenCodigo() throws Exception {
        String t = registrar("Taller Params", "params@test.com");
        error(authGet("/api/reparaciones/estado?estado=NO_EXISTE", t), 400, "PARAMETRO_INVALIDO");
        error(authPost("/api/reparaciones", t, "{ no es json"), 400, "CUERPO_INVALIDO");
    }

    @Test
    void unaCantidadConDecimalesSeRechazaEnVezDeRecortarse() throws Exception {
        String t = registrar("Taller Enteros", "enteros@test.com");

        JsonNode error = error(authPost("/api/inventario", t,
                json(Map.of("nombre", "Pin", "stock", 2.5, "precio", 100.5))), 400, "CUERPO_INVALIDO");

        assertThat(error.get("message").asText()).isEqualTo("El campo stock tiene que ser un número entero, sin decimales.");
        authPost("/api/inventario", t, json(Map.of("nombre", "Pin", "stock", 2, "precio", 100.5)))
                .andExpect(status().isCreated());
    }

    @Test
    void elTopeDelPlanTieneCodigo() throws Exception {
        String t = registrar("Taller Plan", "plan-cod@test.com");
        configurarSuscripcion(t, com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType.FREE,
                com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion.ACTIVA);
        for (int i = 0; i < freeCap; i++) {
            authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                    "clienteNombre", "C", "clienteTelefono", "11555" + String.format("%05d", i),
                    "equipoMarca", "M", "equipoModelo", "X", "descripcionProblema", "z"))).andExpect(status().isCreated());
        }
        error(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "1155599999",
                "equipoMarca", "M", "equipoModelo", "X", "descripcionProblema", "z"))), 402, "LIMITE_PLAN_ALCANZADO");
    }

    @Test
    void soloElTitularAsignaTecnicoYLoDiceConSuCodigo() throws Exception {
        String admin = registrar("Taller Tec", "tec-cod@test.com");
        activarPro(admin);
        String correo = "worker-" + UUID.randomUUID() + "@test.com";
        long worker = idOf(authPost("/api/usuarios", admin, json(Map.of(
                "username", "Empleado", "email", correo, "password", "secret123"))).andExpect(status().isCreated()));
        verificarEmail(correo);
        String workerToken = login(correo, "secret123");

        JsonNode body = error(authPost("/api/reparaciones/ingreso-rapido", workerToken, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "1155500307", "equipoMarca", "M", "equipoModelo", "X",
                "descripcionProblema", "z", "tecnicoId", worker))), 403, "TECNICO_SOLO_TITULAR");
        assertThat(body.get("message").asText()).isEqualTo("Solo el titular puede cambiar el técnico asignado.");
    }

    @Test
    void elRechazoPorRolSigueSiendoGenericoPeroConCodigo() throws Exception {
        String admin = registrar("Taller Rol", "rol-cod@test.com");
        activarPro(admin);
        String correo = "worker-" + UUID.randomUUID() + "@test.com";
        authPost("/api/usuarios", admin, json(Map.of("username", "Empleado", "email", correo, "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail(correo);
        String workerToken = login(correo, "secret123");
        long id = ingreso(admin, "1155500308").at("/reparacion/id").asLong();

        // Borrar es solo del titular (@PreAuthorize).
        error(authDelete("/api/reparaciones/" + id, workerToken), 403, "ACCESO_DENEGADO");
    }
}
