package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantContext;
import com.leonardorozza.mvgrreparacionesbackend.equipos.persistence.EquipoRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.ExportService;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Las asociaciones LAZY (equipo, cliente) tienen que estar disponibles en cada camino de lectura, sin
 * transacción abierta (open-in-view está apagado) y sin depender de ella.
 */
class ReparacionLecturasTests extends IntegrationTestBase {

    @Autowired ReparacionRepository reparaciones;
    @Autowired EquipoRepository equipos;
    @Autowired ExportService exportService;

    private JsonNode ingreso(String token, String telefono, int precio) throws Exception {
        return node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", "Cli", "clienteTelefono", telefono,
                "equipoMarca", "Marca", "equipoModelo", "Modelo", "descripcionProblema", "falla",
                "precioEstimado", precio))).andExpect(status().isCreated()));
    }

    @Test
    void lasConsultasDeLecturaTraenEquipoYClienteSinTransaccion() throws Exception {
        String t = registrar("Taller Lazy", "lazy@test.com");
        JsonNode creada = ingreso(t, "119900", 1000);
        long taller = tallerIdFromToken(t);
        long id = creada.get("reparacion").get("id").asLong();
        long equipo = creada.get("equipoId").asLong();
        long cliente = creada.get("clienteId").asLong();
        String codigo = creada.get("reparacion").get("codigoSeguimiento").asText();

        List<Reparacion> lecturas = new java.util.ArrayList<>();
        lecturas.add(reparaciones.findByIdAndTallerId(id, taller).orElseThrow());
        lecturas.addAll(reparaciones.findAllByTallerId(taller));
        lecturas.addAll(reparaciones.findByEstadoAndTallerId(EstadoReparacion.INGRESADO, taller, PageRequest.of(0, 10)));
        lecturas.addAll(reparaciones.findByEquipoIdAndTallerId(equipo, taller, PageRequest.of(0, 10)));
        lecturas.addAll(reparaciones.findTop5ByTallerIdOrderByIdDesc(taller));
        lecturas.addAll(reparaciones.search(taller, null, null, PageRequest.of(0, 10)).getContent());
        assertThat(lecturas).hasSize(6);
        // Sin sesión abierta: si una asociación quedara sin cargar, esto lanza LazyInitializationException.
        for (Reparacion r : lecturas) {
            assertThat(r.getEquipo().getMarca()).isEqualTo("Marca");
            assertThat(r.getEquipo().getCliente().getNombre()).isEqualTo("Cli");
        }
        // Seguimiento público: solo necesita el equipo.
        Reparacion porCodigo = reparaciones.findByCodigoSeguimientoAndTallerActivoTrue(codigo).orElseThrow();
        assertThat(porCodigo.getEquipo().getModelo()).isEqualTo("Modelo");
        assertThat(equipos.findByIdAndTallerId(equipo, taller).orElseThrow().getCliente().getId()).isEqualTo(cliente);
        assertThat(equipos.findByClienteIdAndTallerId(cliente, taller)).allSatisfy(e ->
                assertThat(e.getCliente().getApellido()).isNotNull());
    }

    @Test
    void seguimientoPublicoYExcelFuncionanConLosDatosDelEquipo() throws Exception {
        String t = registrar("Taller Lazy Pub", "lazy-pub@test.com");
        JsonNode creada = ingreso(t, "119901", 1000);
        String codigo = creada.get("reparacion").get("codigoSeguimiento").asText();

        JsonNode publico = node(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/seguimiento/" + codigo))
                .andExpect(status().isOk()));
        assertThat(publico.toString()).contains("Marca").contains("Modelo");

        TenantContext.setTallerId(tallerIdFromToken(t));
        try {
            assertThat(exportService.exportarExcel(com.leonardorozza.mvgrreparacionesbackend.service.impl.RangoExport.todo(java.time.LocalDate.now()))).isNotEmpty();
        } finally {
            TenantContext.clear();
        }
    }

    @Test
    void listaConYSinCobrosCoincideConElCaminoDeUnaSolaOrden() throws Exception {
        String t = registrar("Taller Mixto", "mixto@test.com");
        activarPro(t);
        long conCobro = ingreso(t, "119902", 5000).get("reparacion").get("id").asLong();
        long sinCobro = ingreso(t, "119903", 5000).get("reparacion").get("id").asLong();
        authPost("/api/reparaciones/" + conCobro + "/cobros", t, json(Map.of("monto", 2000, "metodo", "EFECTIVO")))
                .andExpect(status().isCreated());

        JsonNode lista = node(authGet("/api/reparaciones?size=20", t).andExpect(status().isOk())).get("content");
        for (long id : new long[]{conCobro, sinCobro}) {
            JsonNode enLista = null;
            for (JsonNode fila : lista) if (fila.get("id").asLong() == id) enLista = fila;
            JsonNode detalle = node(authGet("/api/reparaciones/" + id, t).andExpect(status().isOk()));
            assertThat(enLista).isNotNull();
            for (String campo : List.of("cobrado", "saldo", "excedente", "estadoPago", "requiereRevision")) {
                assertThat(enLista.get(campo)).as(campo + " de " + id).isEqualTo(detalle.get(campo));
            }
        }
        for (JsonNode fila : lista) {
            if (fila.get("id").asLong() == sinCobro) {
                assertThat(fila.get("cobrado").decimalValue()).isEqualByComparingTo("0");
                assertThat(fila.get("saldo").decimalValue()).isEqualByComparingTo("5000");
                assertThat(fila.get("estadoPago").asText()).isEqualTo("SIN_COBRAR");
            } else {
                assertThat(fila.get("estadoPago").asText()).isEqualTo("PARCIAL");
            }
        }
    }

    @Test
    void unaOrdenConSoloUnCobroAnuladoNoEsEliminableYElBorradoSeRechaza() throws Exception {
        String t = registrar("Taller Anulado", "anulado@test.com");
        activarPro(t);
        long id = ingreso(t, "119904", 5000).get("reparacion").get("id").asLong();
        long cobro = idOf(authPost("/api/reparaciones/" + id + "/cobros", t, json(Map.of("monto", 5000, "metodo", "EFECTIVO")))
                .andExpect(status().isCreated()));
        authPost("/api/reparaciones/" + id + "/cobros/" + cobro + "/anulacion", t,
                json(Map.of("motivo", "Cobro cargado por error"))).andExpect(status().isOk());

        JsonNode detalle = node(authGet("/api/reparaciones/" + id, t).andExpect(status().isOk()));
        JsonNode lista = node(authGet("/api/reparaciones", t).andExpect(status().isOk())).get("content");
        assertThat(detalle.get("eliminable").asBoolean()).isFalse();
        assertThat(lista.get(0).get("eliminable").asBoolean()).isFalse();
        JsonNode error = node(authDelete("/api/reparaciones/" + id, t).andExpect(status().isConflict()));
        assertThat(error.get("code").asText()).isEqualTo("REPARACION_NO_ELIMINABLE");
    }
}
