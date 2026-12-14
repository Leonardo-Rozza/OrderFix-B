package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Counter staff type without accents: searches must ignore case and diacritics. */
class BusquedaSinAcentosTests extends IntegrationTestBase {

    private int hits(String base, String q, String token) throws Exception {
        JsonNode body = node(mvc.perform(get(base).param("q", q).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()));
        return (int) StreamSupport.stream(body.get("content").spliterator(), false).count();
    }

    private String ingreso(String token, String nombre, String apellido, String tel,
                           String marca, String modelo, String problema) throws Exception {
        JsonNode r = node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", nombre, "clienteApellido", apellido, "clienteTelefono", tel,
                "equipoMarca", marca, "equipoModelo", modelo, "descripcionProblema", problema)))
                .andExpect(status().isCreated()));
        return r.get("reparacion").get("numeroOrden").asText();
    }

    @Test
    void reparacionesClientesYEquiposIgnoranAcentosYMayusculas() throws Exception {
        String t = registrar("Taller Acentos", "acentos@test.com");
        activarPro(t);
        ingreso(t, "Ana", "Pérez", "1198001", "Motorola", "G7", "no carga");
        ingreso(t, "Sofía", "Núñez", "1198002", "Samsung", "A10", "pantalla rota");

        for (String base : new String[]{"/api/reparaciones", "/api/clientes", "/api/equipos"}) {
            assertThat(hits(base, "perez", t)).as(base + " perez").isEqualTo(1);
            assertThat(hits(base, "PÉREZ", t)).as(base + " PÉREZ").isEqualTo(1);
            assertThat(hits(base, "sofia", t)).as(base + " sofia").isEqualTo(1);
            assertThat(hits(base, "nunez", t)).as(base + " nunez").isEqualTo(1);
            assertThat(hits(base, "NÚÑEZ", t)).as(base + " NÚÑEZ").isEqualTo(1);
            assertThat(hits(base, "zzz", t)).as(base + " zzz").isZero();
        }
    }

    @Test
    void reparacionesBuscaPorNumeroDeOrdenCompletoOParcial() throws Exception {
        String t = registrar("Taller Orden", "orden@test.com");
        activarPro(t);
        String primera = ingreso(t, "Ana", "Gómez", "1197001", "Motorola", "G7", "no carga");
        ingreso(t, "Luis", "Ruiz", "1197002", "Samsung", "A10", "pantalla rota");

        assertThat(primera).startsWith("ORD-");
        assertThat(hits("/api/reparaciones", primera, t)).isEqualTo(1);
        assertThat(hits("/api/reparaciones", primera.toLowerCase(), t)).isEqualTo(1);
        assertThat(hits("/api/reparaciones", primera.substring(primera.lastIndexOf('-') + 1), t)).isEqualTo(1);
        assertThat(hits("/api/reparaciones", "ORD-", t)).isEqualTo(2);
    }

    @Test
    void comodinesDeLikeSeBuscanLiteralmente() throws Exception {
        String t = registrar("Taller Comodin", "comodin@test.com");
        activarPro(t);
        ingreso(t, "Ana", "Cien%", "1196001", "Motorola", "G7", "falla");
        ingreso(t, "Beto", "Bajo_guion", "1196002", "Samsung", "A10", "falla");
        ingreso(t, "Carla", "Normal", "1196003", "LG", "K10", "falla");

        for (String base : new String[]{"/api/reparaciones", "/api/clientes", "/api/equipos"}) {
            assertThat(hits(base, "%", t)).as(base + " %").isEqualTo(1);
            assertThat(hits(base, "_", t)).as(base + " _").isEqualTo(1);
            assertThat(hits(base, "o_g", t)).as(base + " o_g").isEqualTo(1);
            assertThat(hits(base, "n%l", t)).as(base + " n%l").isZero();
        }
    }

    @Test
    void laBusquedaNoCruzaTalleres() throws Exception {
        String a = registrar("Taller A Busca", "busca-a@test.com");
        String b = registrar("Taller B Busca", "busca-b@test.com");
        activarPro(a);
        activarPro(b);
        ingreso(a, "Ana", "Pérez", "1195001", "Motorola", "G7", "falla");

        for (String base : new String[]{"/api/reparaciones", "/api/clientes", "/api/equipos"}) {
            assertThat(hits(base, "perez", b)).as(base).isZero();
            assertThat(hits(base, "perez", a)).as(base).isEqualTo(1);
        }
        assertThat(hits("/api/reparaciones", "ORD-", b)).isZero();
    }
}
