package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Reglas de la revisión de Reparaciones: órdenes cerradas bloqueadas, precio final para entregar,
 * transiciones nuevas, borrado solo de errores de carga y exposición de las reglas a la UI.
 */
class ReparacionReglasTests extends IntegrationTestBase {

    @Autowired private com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar businessCalendar;

    private long orden(String t, String tel) throws Exception {
        return ordenCon(t, tel, Map.of());
    }

    private long ordenCon(String t, String tel, Map<String, Object> extra) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of(
                "clienteNombre", "C", "clienteTelefono", tel,
                "equipoMarca", "Motorola", "equipoModelo", "G60", "descripcionProblema", "no carga"));
        body.putAll(extra);
        return node(authPost("/api/reparaciones/ingreso-rapido", t, json(body))
                .andExpect(status().isCreated())).at("/reparacion/id").asLong();
    }

    private JsonNode detalle(String t, long id) throws Exception {
        return node(authGet("/api/reparaciones/" + id, t).andExpect(status().isOk()));
    }

    private void estado(String t, long id, String estado) throws Exception {
        authPatch("/api/reparaciones/" + id + "/estado", t, json(Map.of("estado", estado)))
                .andExpect(status().isOk());
    }

    /** Cancelling requires stating the revision charge; 0 keeps these fixtures neutral. */
    private void cancelar(String t, long id) throws Exception {
        authPatch("/api/reparaciones/" + id + "/estado", t, json(Map.of("estado", "CANCELADO", "precioFinal", 0)))
                .andExpect(status().isOk());
    }

    private void avanzar(String t, long id, String... estados) throws Exception {
        for (String e : estados) {
            estado(t, id, e);
        }
    }

    private Map<String, Object> put(JsonNode actual) {
        Map<String, Object> body = new HashMap<>();
        body.put("equipoId", actual.get("equipoId").asLong());
        body.put("descripcionProblema", actual.get("descripcionProblema").asText());
        return body;
    }

    private void assertError(org.springframework.test.web.servlet.ResultActions r, int status, String code)
            throws Exception {
        JsonNode body = node(r.andExpect(status().is(status)));
        assertThat(body.get("code").asText()).isEqualTo(code);
        // The user reads "reparación" everywhere; "orden" is only the number and the printed document.
        assertThat(body.get("message").asText()).isNotBlank().doesNotContainIgnoringCase("orden");
    }

    // ---------------------------------------------------------------- P1: órdenes cerradas

    @Test
    void ordenCerradaNoSeEditaPeroSiAceptaCobrosYGarantia() throws Exception {
        String t = registrar("Taller Cerrada", "cerrada@test.com");
        activarPro(t);
        long id = ordenCon(t, "1155500001", Map.of("precioEstimado", 5000));
        fijarPrecioFinal(t, id, 5000);
        avanzar(t, id, "EN_PROCESO", "COMPLETADO", "ENTREGADO");

        JsonNode actual = detalle(t, id);
        assertThat(actual.get("editable").asBoolean()).isFalse();

        JsonNode error = node(authPut("/api/reparaciones/" + id, t, json(put(actual)))
                .andExpect(status().isConflict()));
        assertThat(error.get("code").asText()).isEqualTo("REPARACION_CERRADA");
        assertThat(error.get("message").asText())
                .isEqualTo("La reparación está en estado Entregado y ya no se puede modificar. "
                        + "Solo admite cobros y reclamos en garantía.");

        // Seguir cobrando una orden entregada está permitido...
        authPost("/api/reparaciones/" + id + "/cobros", t, json(Map.of("monto", 2000, "metodo", "EFECTIVO")))
                .andExpect(status().isCreated());
        // ...y también abrir un reclamo en garantía.
        authPost("/api/reparaciones/" + id + "/garantia", t, json(Map.of("descripcionProblema", "falla otra vez")))
                .andExpect(status().isCreated());
    }

    @Test
    void canceladaYAbandonadaTampocoSeEditan() throws Exception {
        String t = registrar("Taller Cerrada2", "cerrada2@test.com");
        long cancelada = orden(t, "1155500002");
        cancelar(t, cancelada);
        long abandonada = orden(t, "1155500003");
        avanzar(t, abandonada, "EN_PROCESO", "COMPLETADO");
        // Abandoning requires confirming the final price in the same request; 0 keeps this fixture neutral.
        authPatch("/api/reparaciones/" + abandonada + "/estado", t,
                json(Map.of("estado", "ABANDONADO", "precioFinal", 0))).andExpect(status().isOk());

        for (long id : List.of(cancelada, abandonada)) {
            JsonNode actual = detalle(t, id);
            assertThat(actual.get("editable").asBoolean()).isFalse();
            assertError(authPut("/api/reparaciones/" + id, t, json(put(actual))), 409, "REPARACION_CERRADA");
        }
    }

    @Test
    void ordenAbiertaSiSeEdita() throws Exception {
        String t = registrar("Taller Abierta", "abierta@test.com");
        long id = orden(t, "1155500004");
        JsonNode actual = detalle(t, id);
        assertThat(actual.get("editable").asBoolean()).isTrue();
        authPut("/api/reparaciones/" + id, t, json(put(actual))).andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- P2: precio final para entregar

    @Test
    void elPatchDeEstadoAceptaElPrecioFinalAlEntregar() throws Exception {
        String t = registrar("Taller Patch Precio", "patch-precio@test.com");
        long id = orden(t, "1155500051");
        avanzar(t, id, "EN_PROCESO", "COMPLETADO");

        JsonNode entregada = node(authPatch("/api/reparaciones/" + id + "/estado", t,
                json(Map.of("estado", "ENTREGADO", "precioFinal", 1500.5))).andExpect(status().isOk()));

        assertThat(entregada.get("estado").asText()).isEqualTo("ENTREGADO");
        assertThat(entregada.get("precioFinal").decimalValue()).isEqualByComparingTo("1500.5");
        assertThat(entregada.get("fechaEntrega").asText()).isEqualTo(businessCalendar.hoy().toString());
    }

    @Test
    void elPatchNoBajaElPrecioFinalPorDebajoDeLoCobrado() throws Exception {
        String t = registrar("Taller Patch Cobrado", "patch-cobrado@test.com");
        long id = ordenCon(t, "1155500058", Map.of("precioEstimado", 3000));
        avanzar(t, id, "EN_PROCESO", "COMPLETADO");
        authPost("/api/reparaciones/" + id + "/cobros", t, json(Map.of("monto", 2000, "metodo", "EFECTIVO")))
                .andExpect(status().isCreated());

        assertError(authPatch("/api/reparaciones/" + id + "/estado", t,
                json(Map.of("estado", "ENTREGADO", "precioFinal", 1000))), 409, "TOTAL_MENOR_QUE_COBRADO");
        JsonNode igual = detalle(t, id);
        assertThat(igual.get("estado").asText()).isEqualTo("COMPLETADO");
        assertThat(igual.get("precioFinal").isNull()).isTrue();

        // Igual a lo cobrado o más sí se acepta.
        authPatch("/api/reparaciones/" + id + "/estado", t, json(Map.of("estado", "ENTREGADO", "precioFinal", 2000)))
                .andExpect(status().isOk());
    }

    @Test
    void elPatchDeEstadoAceptaPrecioFinalCeroYSigueExigiendoElPrecioSiNoHay() throws Exception {
        String t = registrar("Taller Patch Cero", "patch-cero@test.com");
        long sinPrecio = orden(t, "1155500052");
        long conCero = orden(t, "1155500053");
        avanzar(t, sinPrecio, "EN_PROCESO", "COMPLETADO");
        avanzar(t, conCero, "EN_PROCESO", "COMPLETADO");

        assertError(authPatch("/api/reparaciones/" + sinPrecio + "/estado", t, json(Map.of("estado", "ENTREGADO"))),
                409, "PRECIO_FINAL_REQUERIDO");
        authPatch("/api/reparaciones/" + conCero + "/estado", t, json(Map.of("estado", "ENTREGADO", "precioFinal", 0)))
                .andExpect(status().isOk());
        assertThat(detalle(t, conCero).get("estado").asText()).isEqualTo("ENTREGADO");
    }

    @Test
    void elPrecioDelPatchNoSeGuardaSiLaTransicionFalla() throws Exception {
        String t = registrar("Taller Patch Falla", "patch-falla@test.com");
        long id = orden(t, "1155500054");

        assertError(authPatch("/api/reparaciones/" + id + "/estado", t,
                json(Map.of("estado", "ENTREGADO", "precioFinal", 999))), 409, "TRANSICION_INVALIDA");
        assertThat(detalle(t, id).get("precioFinal").isNull()).isTrue();
    }

    @Test
    void elPatchPuedeFijarElPrecioEnUnaOrdenAbiertaPeroNuncaEnUnaCerrada() throws Exception {
        String t = registrar("Taller Patch Abierta", "patch-abierta@test.com");
        long abierta = orden(t, "1155500055");
        authPatch("/api/reparaciones/" + abierta + "/estado", t, json(Map.of("estado", "EN_PROCESO", "precioFinal", 700)))
                .andExpect(status().isOk());
        assertThat(detalle(t, abierta).get("precioFinal").decimalValue()).isEqualByComparingTo("700");

        long cerrada = orden(t, "1155500056");
        authPatch("/api/reparaciones/" + cerrada + "/estado", t, json(Map.of("estado", "CANCELADO", "precioFinal", 0)))
                .andExpect(status().isOk());
        assertError(authPatch("/api/reparaciones/" + cerrada + "/estado", t,
                json(Map.of("estado", "CANCELADO", "precioFinal", 10))), 409, "REPARACION_CERRADA");
        assertThat(detalle(t, cerrada).get("precioFinal").decimalValue()).isEqualByComparingTo("0");
    }

    @Test
    void elPrecioFinalDelPatchSeValida() throws Exception {
        String t = registrar("Taller Patch Valida", "patch-valida@test.com");
        long id = orden(t, "1155500057");
        avanzar(t, id, "EN_PROCESO", "COMPLETADO");

        authPatch("/api/reparaciones/" + id + "/estado", t, json(Map.of("estado", "ENTREGADO", "precioFinal", -1)))
                .andExpect(status().isBadRequest());
        authPatch("/api/reparaciones/" + id + "/estado", t, json(Map.of("estado", "ENTREGADO", "precioFinal", 123456789)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void entregarExigePrecioFinalPeroCeroEsValido() throws Exception {
        String t = registrar("Taller Precio", "precio@test.com");
        long id = orden(t, "1155500005");
        avanzar(t, id, "EN_PROCESO", "COMPLETADO");

        assertError(authPatch("/api/reparaciones/" + id + "/estado", t, json(Map.of("estado", "ENTREGADO"))),
                409, "PRECIO_FINAL_REQUERIDO");
        assertThat(detalle(t, id).get("estado").asText()).isEqualTo("COMPLETADO");

        // Tampoco por PUT.
        Map<String, Object> body = put(detalle(t, id));
        body.put("estado", "ENTREGADO");
        assertError(authPut("/api/reparaciones/" + id, t, json(body)), 409, "PRECIO_FINAL_REQUERIDO");

        // Con precio final 0 (garantía, sin cargo) se entrega.
        fijarPrecioFinal(t, id, 0);
        estado(t, id, "ENTREGADO");
        assertThat(detalle(t, id).get("estado").asText()).isEqualTo("ENTREGADO");
    }

    @Test
    void entregarConSaldoPendienteEstaPermitido() throws Exception {
        String t = registrar("Taller Saldo", "saldo@test.com");
        long id = orden(t, "1155500006");
        fijarPrecioFinal(t, id, 8000);
        avanzar(t, id, "EN_PROCESO", "COMPLETADO", "ENTREGADO");

        JsonNode entregada = detalle(t, id);
        assertThat(entregada.get("saldo").asInt()).isEqualTo(8000);
        assertThat(entregada.get("cobrado").asInt()).isZero();
    }

    @Test
    void saltoInvalidoAEntregadoReportaLaTransicionNoElPrecio() throws Exception {
        String t = registrar("Taller Salto", "salto@test.com");
        long id = orden(t, "1155500007");
        JsonNode error = node(authPatch("/api/reparaciones/" + id + "/estado", t,
                json(Map.of("estado", "ENTREGADO"))).andExpect(status().isConflict()));
        assertThat(error.get("code").asText()).isEqualTo("TRANSICION_INVALIDA");
        assertThat(error.get("message").asText()).isEqualTo("No se puede pasar de Ingresado a Entregado.");
    }

    // ---------------------------------------------------------------- P3: transiciones nuevas

    @Test
    void retrabajoYDevolucionSinReparar() throws Exception {
        String t = registrar("Taller Trans", "trans@test.com");
        long a = orden(t, "1155500008");
        avanzar(t, a, "EN_PROCESO", "COMPLETADO", "EN_PROCESO");
        assertThat(detalle(t, a).get("estado").asText()).isEqualTo("EN_PROCESO");

        long b = orden(t, "1155500009");
        avanzar(t, b, "EN_PROCESO", "LISTO_SIN_REPARAR");
        assertThat(detalle(t, b).get("estado").asText()).isEqualTo("LISTO_SIN_REPARAR");
    }

    // ---------------------------------------------------------------- P4: borrado

    @Test
    void soloSeBorraUnaOrdenRecienIngresadaYSinHistorial() throws Exception {
        String t = registrar("Taller Borrar", "borrar@test.com");
        long limpia = orden(t, "1155500010");
        assertThat(detalle(t, limpia).get("eliminable").asBoolean()).isTrue();
        authDelete("/api/reparaciones/" + limpia, t).andExpect(status().isNoContent());
        authGet("/api/reparaciones/" + limpia, t).andExpect(status().isNotFound());

        long enDiagnostico = orden(t, "1155500011");
        estado(t, enDiagnostico, "EN_DIAGNOSTICO");
        assertThat(detalle(t, enDiagnostico).get("eliminable").asBoolean()).isFalse();
        JsonNode error = node(authDelete("/api/reparaciones/" + enDiagnostico, t).andExpect(status().isConflict()));
        assertThat(error.get("code").asText()).isEqualTo("REPARACION_NO_ELIMINABLE");
        assertThat(error.get("message").asText()).startsWith("Solo se pueden eliminar órdenes recién ingresadas");
        authGet("/api/reparaciones/" + enDiagnostico, t).andExpect(status().isOk());
    }

    @Test
    void cobroPresupuestoOrepuestoImpidenBorrar() throws Exception {
        String t = registrar("Taller Borrar2", "borrar2@test.com");
        activarPro(t);

        long conCobro = ordenCon(t, "1155500012", Map.of("precioEstimado", 5000));
        long cobro = idOf(authPost("/api/reparaciones/" + conCobro + "/cobros", t,
                json(Map.of("monto", 1000, "metodo", "EFECTIVO"))).andExpect(status().isCreated()));
        assertNoEliminable(t, conCobro);
        // Un cobro anulado también cuenta: el movimiento se conserva.
        authPost("/api/reparaciones/" + conCobro + "/cobros/" + cobro + "/anulacion", t,
                json(Map.of("motivo", "Cobro cargado por error"))).andExpect(status().isOk());
        assertNoEliminable(t, conCobro);

        long conPresupuesto = orden(t, "1155500013");
        authPost("/api/reparaciones/" + conPresupuesto + "/presupuestos", t, json(Map.of(
                "items", List.of(Map.of("descripcion", "Modulo", "cantidad", 1, "precioUnitario", 9000)))))
                .andExpect(status().isCreated());
        assertNoEliminable(t, conPresupuesto);

        long conRepuesto = orden(t, "1155500014");
        authPost("/api/repuestos", t, json(Map.of(
                "nombre", "Pin de carga", "precio", 3000, "reparacionId", conRepuesto)))
                .andExpect(status().isCreated());
        assertNoEliminable(t, conRepuesto);
    }

    private void assertNoEliminable(String t, long id) throws Exception {
        assertThat(detalle(t, id).get("eliminable").asBoolean()).isFalse();
        assertError(authDelete("/api/reparaciones/" + id, t), 409, "REPARACION_NO_ELIMINABLE");
        authGet("/api/reparaciones/" + id, t).andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- reglas expuestas a la UI

    @Test
    void laRespuestaExponeEditableEliminableYTransiciones() throws Exception {
        String t = registrar("Taller Expone", "expone@test.com");
        long id = orden(t, "1155500015");

        JsonNode d = detalle(t, id);
        assertThat(d.get("editable").asBoolean()).isTrue();
        assertThat(d.get("eliminable").asBoolean()).isTrue();
        assertThat(textos(d.get("transicionesPermitidas")))
                .containsExactly("EN_DIAGNOSTICO", "PRESUPUESTADO", "EN_PROCESO", "CANCELADO");

        // Mismas reglas en el PATCH de estado.
        JsonNode patched = node(authPatch("/api/reparaciones/" + id + "/estado", t,
                json(Map.of("estado", "EN_PROCESO"))).andExpect(status().isOk()));
        assertThat(patched.get("eliminable").asBoolean()).isFalse();
        assertThat(textos(patched.get("transicionesPermitidas")))
                .containsExactly("ESPERANDO_REPUESTO", "ESPERANDO_ADICIONAL", "NO_REPARABLE",
                        "COMPLETADO", "LISTO_SIN_REPARAR");

        // Y en el PUT.
        JsonNode putResponse = node(authPut("/api/reparaciones/" + id, t, json(put(d))).andExpect(status().isOk()));
        assertThat(putResponse.get("editable").asBoolean()).isTrue();
        assertThat(putResponse.get("transicionesPermitidas")).isNotEmpty();
    }

    @Test
    void terminalesNoOfrecenTransiciones() throws Exception {
        String t = registrar("Taller Term", "term@test.com");
        long id = orden(t, "1155500016");
        JsonNode cancelada = node(authPatch("/api/reparaciones/" + id + "/estado", t,
                json(Map.of("estado", "CANCELADO", "precioFinal", 0))).andExpect(status().isOk()));
        assertThat(cancelada.get("editable").asBoolean()).isFalse();
        assertThat(cancelada.get("eliminable").asBoolean()).isFalse();
        assertThat(cancelada.get("transicionesPermitidas")).isEmpty();
    }

    @Test
    void listasYDashboardTrabajanEnLote() throws Exception {
        String t = registrar("Taller Lote", "lote@test.com");
        activarPro(t);
        long limpia = orden(t, "1155500017");
        long conCobro = ordenCon(t, "1155500018", Map.of("precioEstimado", 4000));
        authPost("/api/reparaciones/" + conCobro + "/cobros", t, json(Map.of("monto", 500, "metodo", "EFECTIVO")))
                .andExpect(status().isCreated());
        long cancelada = orden(t, "1155500019");
        cancelar(t, cancelada);

        Map<Long, JsonNode> porId = new HashMap<>();
        for (JsonNode r : node(authGet("/api/reparaciones?size=50", t).andExpect(status().isOk())).get("content")) {
            porId.put(r.get("id").asLong(), r);
        }
        assertThat(porId.get(limpia).get("eliminable").asBoolean()).isTrue();
        assertThat(porId.get(conCobro).get("eliminable").asBoolean()).isFalse();
        assertThat(porId.get(cancelada).get("editable").asBoolean()).isFalse();
        assertThat(porId.get(limpia).get("transicionesPermitidas")).isNotEmpty();

        JsonNode porEstado = node(authGet("/api/reparaciones/estado?estado=INGRESADO", t).andExpect(status().isOk()));
        assertThat(porEstado).hasSize(2);
        porEstado.forEach(r -> assertThat(r.has("eliminable")).isTrue());

        long equipo = detalle(t, limpia).get("equipoId").asLong();
        JsonNode porEquipo = node(authGet("/api/reparaciones/equipo/" + equipo, t).andExpect(status().isOk()));
        assertThat(porEquipo.get(0).get("eliminable").asBoolean()).isTrue();

        JsonNode dashboard = node(authGet("/api/dashboard", t).andExpect(status().isOk()));
        JsonNode ultima = null;
        for (JsonNode r : dashboard.get("ultimasReparaciones")) {
            if (r.get("id").asLong() == conCobro) ultima = r;
        }
        assertThat(ultima).isNotNull();
        assertThat(ultima.get("eliminable").asBoolean()).isFalse();
        assertThat(ultima.get("transicionesPermitidas")).isNotEmpty();
    }

    private List<String> textos(JsonNode array) {
        List<String> out = new ArrayList<>();
        array.forEach(n -> out.add(n.asText()));
        return out;
    }

    // ---------------------------------------------------------------- estado inicial

    @Test
    void soloSePuedeCrearEnIngresadoDiagnosticoOEnProceso() throws Exception {
        String t = registrar("Taller Inicial", "inicial@test.com");
        long equipo = node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "1155500020",
                "equipoMarca", "M", "equipoModelo", "X", "descripcionProblema", "z")))
                .andExpect(status().isCreated())).get("equipoId").asLong();

        for (String invalido : List.of("ENTREGADO", "CANCELADO", "COMPLETADO", "ABANDONADO", "PRESUPUESTADO")) {
            assertError(authPost("/api/reparaciones", t, json(Map.of(
                    "equipoId", equipo, "descripcionProblema", "x", "estado", invalido))),
                    400, "ESTADO_INICIAL_INVALIDO");
        }
        for (String valido : List.of("INGRESADO", "EN_DIAGNOSTICO", "EN_PROCESO")) {
            JsonNode creada = node(authPost("/api/reparaciones", t, json(Map.of(
                    "equipoId", equipo, "descripcionProblema", "x", "estado", valido)))
                    .andExpect(status().isCreated()));
            assertThat(creada.get("estado").asText()).isEqualTo(valido);
        }
        JsonNode porDefecto = node(authPost("/api/reparaciones", t, json(Map.of(
                "equipoId", equipo, "descripcionProblema", "x"))).andExpect(status().isCreated()));
        assertThat(porDefecto.get("estado").asText()).isEqualTo("INGRESADO");
    }

    // ---------------------------------------------------------------- fechas

    @Test
    void fechaDeIngresoPorDefectoYFechaDeEntregaAlEntregar() throws Exception {
        String t = registrar("Taller Fechas", "fechas@test.com");
        String hoy = businessCalendar.hoy().toString();

        long rapida = orden(t, "1155500021");
        JsonNode d = detalle(t, rapida);
        assertThat(d.get("fechaIngreso").asText()).isEqualTo(hoy);
        assertThat(d.get("fechaEntrega").isNull()).isTrue();

        JsonNode creada = node(authPost("/api/reparaciones", t, json(Map.of(
                "equipoId", d.get("equipoId").asLong(), "descripcionProblema", "x")))
                .andExpect(status().isCreated()));
        assertThat(creada.get("fechaIngreso").asText()).isEqualTo(hoy);

        // Una fecha explícita se respeta.
        JsonNode conFecha = node(authPost("/api/reparaciones", t, json(Map.of(
                "equipoId", d.get("equipoId").asLong(), "descripcionProblema", "x",
                "fechaIngreso", "2026-01-15"))).andExpect(status().isCreated()));
        assertThat(conFecha.get("fechaIngreso").asText()).isEqualTo("2026-01-15");

        fijarPrecioFinal(t, rapida, 0);
        // Reeditar no pierde la fecha de ingreso.
        assertThat(detalle(t, rapida).get("fechaIngreso").asText()).isEqualTo(hoy);
        avanzar(t, rapida, "EN_PROCESO", "COMPLETADO", "ENTREGADO");
        assertThat(detalle(t, rapida).get("fechaEntrega").asText()).isEqualTo(hoy);
    }
}
