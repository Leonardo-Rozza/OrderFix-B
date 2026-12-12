package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F4: una orden completa (cliente, equipo y todos los detalles) se crea en un solo request y en una
 * sola transacción. F8: el teléfono tiene que parecer un teléfono.
 */
class IngresoRapidoDetallesTests extends IntegrationTestBase {

    private static final String PATTERN = "L-9-3-2-1";
    private static final String PIN = "482915";

    @Autowired private JdbcTemplate jdbc;

    private Map<String, Object> minimo(String telefono) {
        return new HashMap<>(Map.of(
                "clienteNombre", "Lucía", "clienteTelefono", telefono,
                "equipoMarca", "Samsung", "equipoModelo", "A54", "descripcionProblema", "Pantalla rota"));
    }

    private long contar(String tabla) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tabla, Long.class);
    }

    private long empleado(String admin, String email) throws Exception {
        long id = idOf(authPost("/api/usuarios", admin, json(Map.of(
                "username", "Tecnico", "email", email, "password", "secret123")))
                .andExpect(status().isCreated()));
        verificarEmail(email);
        return id;
    }

    @Test
    void unSoloRequestCreaLaOrdenCompletaConSusDetalles() throws Exception {
        String admin = registrar("Taller Completo", "completo@test.com");
        activarPro(admin);
        long tecnico = empleado(admin, "tec-" + UUID.randomUUID() + "@test.com");

        Map<String, Object> body = minimo("+54 (11) 5550-0001");
        body.put("precioEstimado", 15000);
        body.put("precioFinal", 18000);
        body.put("estado", "EN_DIAGNOSTICO");
        body.put("fechaIngreso", "2026-03-02");
        body.put("fechaEstimadaEntrega", "2026-03-09");
        body.put("patronDesbloqueo", PATTERN);
        body.put("pinDesbloqueo", PIN);
        body.put("accesorios", "Funda y cargador");
        body.put("condicionesIngreso", "Marco doblado");
        body.put("observaciones", "El cliente retira el viernes");
        body.put("mojado", true);
        body.put("trabajoEnPlaca", true);
        body.put("noTesteableAlIngreso", true);
        body.put("tieneBloqueoPantalla", true);
        body.put("tieneCuentaVinculada", "GOOGLE");
        body.put("clienteConoceCredenciales", true);
        body.put("tecnicoId", tecnico);
        body.put("garantiaDias", 30);
        body.put("garantiaCondiciones", "No cubre golpes");

        JsonNode creado = node(authPost("/api/reparaciones/ingreso-rapido", admin, json(body))
                .andExpect(status().isCreated()));
        JsonNode r = creado.get("reparacion");
        assertThat(creado.get("clienteNuevo").asBoolean()).isTrue();
        // La respuesta del alta nunca incluye las credenciales en claro.
        assertThat(creado.toString()).doesNotContain(PATTERN, PIN);

        JsonNode d = node(authGet("/api/reparaciones/" + r.get("id").asLong(), admin).andExpect(status().isOk()));
        assertThat(d.get("estado").asText()).isEqualTo("EN_DIAGNOSTICO");
        assertThat(d.get("precioEstimado").asInt()).isEqualTo(15000);
        assertThat(d.get("precioFinal").asInt()).isEqualTo(18000);
        assertThat(d.get("fechaIngreso").asText()).isEqualTo("2026-03-02");
        assertThat(d.get("fechaEstimadaEntrega").asText()).isEqualTo("2026-03-09");
        assertThat(d.get("accesorios").asText()).isEqualTo("Funda y cargador");
        assertThat(d.get("condicionesIngreso").asText()).isEqualTo("Marco doblado");
        assertThat(d.get("observaciones").asText()).isEqualTo("El cliente retira el viernes");
        assertThat(d.get("mojado").asBoolean()).isTrue();
        assertThat(d.get("trabajoEnPlaca").asBoolean()).isTrue();
        assertThat(d.get("noTesteableAlIngreso").asBoolean()).isTrue();
        assertThat(d.get("tieneBloqueoPantalla").asBoolean()).isTrue();
        assertThat(d.get("tieneCuentaVinculada").asText()).isEqualTo("GOOGLE");
        assertThat(d.get("clienteConoceCredenciales").asBoolean()).isTrue();
        assertThat(d.get("tecnicoId").asLong()).isEqualTo(tecnico);
        assertThat(d.get("garantiaDias").asInt()).isEqualTo(30);
        assertThat(d.get("garantiaCondiciones").asText()).isEqualTo("No cubre golpes");
        // El detalle autenticado las descifra...
        assertThat(d.get("patronDesbloqueo").asText()).isEqualTo(PATTERN);
        assertThat(d.get("pinDesbloqueo").asText()).isEqualTo(PIN);

        // ...pero en la base solo hay texto cifrado.
        Map<String, Object> fila = jdbc.queryForMap(
                "SELECT patron_desbloqueo_cifrado, pin_desbloqueo_cifrado FROM reparaciones WHERE id = ?",
                r.get("id").asLong());
        assertThat((String) fila.get("patron_desbloqueo_cifrado")).startsWith("v1:").doesNotContain(PATTERN);
        assertThat((String) fila.get("pin_desbloqueo_cifrado")).startsWith("v1:").doesNotContain(PIN);
    }

    @Test
    void sinDetallesSeComportaComoAntes() throws Exception {
        String t = registrar("Taller Minimo", "minimo@test.com");
        JsonNode creado = node(authPost("/api/reparaciones/ingreso-rapido", t, json(minimo("1155500101")))
                .andExpect(status().isCreated()));
        JsonNode r = creado.get("reparacion");
        assertThat(r.get("estado").asText()).isEqualTo("INGRESADO");
        assertThat(r.get("tieneCuentaVinculada").asText()).isEqualTo("NINGUNA");
        assertThat(r.get("fechaIngreso").isNull()).isFalse();
        assertThat(r.get("precioFinal").isNull()).isTrue();
        assertThat(r.get("tecnicoId").isNull()).isTrue();
    }

    @Test
    void unEstadoInicialInvalidoNoCreaNada() throws Exception {
        String t = registrar("Taller Estado", "estado-ir@test.com");
        long clientes = contar("clientes");
        long ordenes = contar("reparaciones");

        Map<String, Object> body = minimo("1155500102");
        body.put("estado", "ENTREGADO");
        JsonNode error = node(authPost("/api/reparaciones/ingreso-rapido", t, json(body))
                .andExpect(status().isBadRequest()));
        assertThat(error.get("code").asText()).isEqualTo("ESTADO_INICIAL_INVALIDO");
        assertThat(contar("clientes")).isEqualTo(clientes);
        assertThat(contar("reparaciones")).isEqualTo(ordenes);

        for (String valido : new String[]{"INGRESADO", "EN_DIAGNOSTICO", "EN_PROCESO"}) {
            Map<String, Object> ok = minimo("1155500" + (200 + valido.length()));
            ok.put("estado", valido);
            assertThat(node(authPost("/api/reparaciones/ingreso-rapido", t, json(ok))
                    .andExpect(status().isCreated())).at("/reparacion/estado").asText()).isEqualTo(valido);
        }
    }

    @Test
    void unEmpleadoNoAsignaTecnicoYNoQuedaNadaAMedias() throws Exception {
        String admin = registrar("Taller Atomico", "atomico@test.com");
        activarPro(admin);
        String correo = "worker-" + UUID.randomUUID() + "@test.com";
        long worker = empleado(admin, correo);
        String workerToken = login(correo, "secret123");
        long clientes = contar("clientes");
        long equipos = contar("equipos");
        long ordenes = contar("reparaciones");

        Map<String, Object> body = minimo("1155500103");
        body.put("tecnicoId", worker);
        authPost("/api/reparaciones/ingreso-rapido", workerToken, json(body)).andExpect(status().isForbidden());

        assertThat(contar("clientes")).isEqualTo(clientes);
        assertThat(contar("equipos")).isEqualTo(equipos);
        assertThat(contar("reparaciones")).isEqualTo(ordenes);

        // Sin técnico, el mismo empleado sí puede cargar la orden completa.
        body.remove("tecnicoId");
        body.put("observaciones", "carga del empleado");
        authPost("/api/reparaciones/ingreso-rapido", workerToken, json(body)).andExpect(status().isCreated());
    }

    @Test
    void unTecnicoDeOtroTallerNoSePuedeAsignar() throws Exception {
        String a = registrar("Taller A", "ta@test.com");
        String b = registrar("Taller B", "tb@test.com");
        activarPro(b);
        long ajeno = empleado(b, "ajeno-" + UUID.randomUUID() + "@test.com");
        long ordenes = contar("reparaciones");

        Map<String, Object> body = minimo("1155500104");
        body.put("tecnicoId", ajeno);
        JsonNode error = node(authPost("/api/reparaciones/ingreso-rapido", a, json(body))
                .andExpect(status().isNotFound()));
        assertThat(error.get("code").asText()).isEqualTo("TECNICO_NO_DISPONIBLE");
        assertThat(contar("reparaciones")).isEqualTo(ordenes);
    }

    @Test
    void unTecnicoInvalidoNoConsumeElCupoMensualDelPlanFree() throws Exception {
        String admin = registrar("Taller Cupo", "cupo@test.com");
        activarPro(admin);
        String correo = "worker-" + UUID.randomUUID() + "@test.com";
        long worker = empleado(admin, correo);
        String workerToken = login(correo, "secret123");
        String otro = registrar("Taller Cupo Otro", "cupo-otro@test.com");
        activarPro(otro);
        long ajeno = empleado(otro, "ajeno-" + UUID.randomUUID() + "@test.com");
        configurarSuscripcion(admin, PlanType.FREE, EstadoSuscripcion.ACTIVA);
        long taller = tallerIdFromToken(admin);
        int antes = suscripcionRepository.findByTallerId(taller).orElseThrow().getReparacionesMes();

        Map<String, Object> body = minimo("1155500106");
        body.put("tecnicoId", worker);
        authPost("/api/reparaciones/ingreso-rapido", workerToken, json(body)).andExpect(status().isForbidden());
        body.put("tecnicoId", ajeno);
        authPost("/api/reparaciones/ingreso-rapido", admin, json(body)).andExpect(status().isNotFound());

        assertThat(suscripcionRepository.findByTallerId(taller).orElseThrow().getReparacionesMes()).isEqualTo(antes);
        body.remove("tecnicoId");
        authPost("/api/reparaciones/ingreso-rapido", admin, json(body)).andExpect(status().isCreated());
        assertThat(suscripcionRepository.findByTallerId(taller).orElseThrow().getReparacionesMes()).isEqualTo(antes + 1);
    }

    @Test
    void elClienteConTelefonoLegadoSePuedeEditarSinTocarElTelefono() throws Exception {
        String t = registrar("Taller Legado", "legado@test.com");
        long id = idOf(authPost("/api/clientes", t, json(Map.of("nombre", "A", "apellido", "B",
                "telefono", "1155500107"))).andExpect(status().isOk()));
        jdbc.update("UPDATE clientes SET telefono='7001' WHERE id=?", id); // dato previo a la regla

        // Mismo teléfono legado: se puede corregir el resto de los datos.
        authPut("/api/clientes/" + id, t, json(Map.of("nombre", "Nuevo", "apellido", "B", "telefono", "7001")))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT nombre FROM clientes WHERE id=?", String.class, id)).isEqualTo("Nuevo");

        // Cambiarlo a otro inválido sí se rechaza, como campo; a uno válido se acepta.
        JsonNode error = node(authPut("/api/clientes/" + id, t, json(Map.of("nombre", "Nuevo", "apellido", "B",
                "telefono", "8002"))).andExpect(status().isBadRequest()));
        assertThat(error.get("code").asText()).isEqualTo("VALIDACION_FALLIDA");
        assertThat(error.at("/details/campos").has("telefono")).isTrue();
        authPut("/api/clientes/" + id, t, json(Map.of("nombre", "Nuevo", "apellido", "B", "telefono", "1155500108")))
                .andExpect(status().isOk());

        // Crear sigue exigiendo el formato.
        authPost("/api/clientes", t, json(Map.of("nombre", "A", "apellido", "B", "telefono", "7001")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void lasLongitudesSeValidanEnElBorde() throws Exception {
        String t = registrar("Taller Largos", "largos@test.com");
        Map<String, Object> body = minimo("1155500105");
        body.put("descripcionProblema", "x".repeat(256));
        body.put("observaciones", "y".repeat(1001));
        JsonNode error = node(authPost("/api/reparaciones/ingreso-rapido", t, json(body))
                .andExpect(status().isBadRequest()));
        assertThat(error.get("message").asText()).contains("descripcionProblema").contains("observaciones");
    }

    // ---------------------------------------------------------------- F8: teléfono

    @ParameterizedTest
    @ValueSource(strings = {"abc", "12345", "tel: 1155500106", "1155500106x", "11.5550.0106", "++++", "      ", "1 2 3 4 5"})
    void unTelefonoQueNoLoEsSeRechazaEnIngresoRapidoYEnClientes(String telefono) throws Exception {
        String t = registrar("Taller Tel-" + Math.abs(telefono.hashCode()), "tel-" + Math.abs(telefono.hashCode()) + "@test.com");

        JsonNode ingreso = node(authPost("/api/reparaciones/ingreso-rapido", t, json(minimo(telefono)))
                .andExpect(status().isBadRequest()));
        assertThat(ingreso.get("message").asText()).contains("clienteTelefono");

        JsonNode cliente = node(authPost("/api/clientes", t, json(Map.of(
                "nombre", "Ana", "apellido", "Paz", "telefono", telefono)))
                .andExpect(status().isBadRequest()));
        assertThat(cliente.get("message").asText()).contains("telefono");
    }

    @ParameterizedTest
    @ValueSource(strings = {"123456", "+54 9 11 5550-0107", "(011) 5550-0108", "11-5550-0109", "+5491155500110"})
    void unTelefonoConFormatoValidoSeAcepta(String telefono) throws Exception {
        String t = registrar("Taller Ok-" + Math.abs(telefono.hashCode()), "tel-ok-" + Math.abs(telefono.hashCode()) + "@test.com");
        authPost("/api/reparaciones/ingreso-rapido", t, json(minimo(telefono))).andExpect(status().isCreated());
    }

    @Test
    void elTelefonoDeUnClienteExistenteTambienSeValidaAlActualizar() throws Exception {
        String t = registrar("Taller Upd", "tel-upd@test.com");
        long id = idOf(authPost("/api/clientes", t, json(Map.of(
                "nombre", "Ana", "apellido", "Paz", "telefono", "1155500111"))).andExpect(status().isOk()));
        authPut("/api/clientes/" + id, t, json(Map.of("nombre", "Ana", "apellido", "Paz", "telefono", "hola")))
                .andExpect(status().isBadRequest());
        authPut("/api/clientes/" + id, t, json(Map.of("nombre", "Ana", "apellido", "Paz", "telefono", "+54 11 5550 0112")))
                .andExpect(status().isOk());
    }

    @Test
    void elTelefonoNoPuedeSuperarLos20Caracteres() throws Exception {
        String t = registrar("Taller Max", "tel-max@test.com");
        authPost("/api/reparaciones/ingreso-rapido", t, json(minimo("1".repeat(21)))).andExpect(status().isBadRequest());
        authPost("/api/reparaciones/ingreso-rapido", t, json(minimo("1".repeat(20)))).andExpect(status().isCreated());
    }
}
