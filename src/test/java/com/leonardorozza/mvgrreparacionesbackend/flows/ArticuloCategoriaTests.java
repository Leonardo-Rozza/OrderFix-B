package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The category of an article: optional, one spelling per workshop, and set in bulk. */
class ArticuloCategoriaTests extends IntegrationTestBase {

    private String taller() throws Exception {
        String u = UUID.randomUUID().toString();
        String token = registrar("Taller Categoria " + u, "categoria-" + u + "@test.com");
        activarPro(token);
        return token;
    }

    private static Map<String, Object> cuerpo(String nombre, String categoria) {
        Map<String, Object> body = new HashMap<>(Map.of("nombre", nombre, "precio", 1000, "stock", 5));
        if (categoria != null) body.put("categoria", categoria);
        return body;
    }

    private JsonNode crear(String t, String nombre, String categoria) throws Exception {
        return node(authPost("/api/inventario", t, json(cuerpo(nombre, categoria))).andExpect(status().isCreated()));
    }

    private JsonNode leer(String t, long id) throws Exception {
        return node(authGet("/api/inventario/" + id, t).andExpect(status().isOk()));
    }

    private JsonNode categorias(String t) throws Exception {
        return node(authGet("/api/inventario/categorias", t).andExpect(status().isOk()));
    }

    @Test
    void anotherSpellingOfTheSameCategoryTakesTheExistingOne() throws Exception {
        String t = taller();
        assertThat(crear(t, "Batería A10", "  Baterías ").get("categoria").asText()).isEqualTo("Baterías");
        assertThat(crear(t, "Batería A20", "BATERIAS").get("categoria").asText()).isEqualTo("Baterías");
        assertThat(crear(t, "Cable", "Cables   y  fichas").get("categoria").asText()).isEqualTo("Cables y fichas");
        assertThat(crear(t, "Tornillo", "   ").get("categoria").isNull()).isTrue();

        JsonNode lista = categorias(t);
        assertThat(lista).hasSize(2);
        assertThat(lista.get(0).get("nombre").asText()).isEqualTo("Baterías");
        assertThat(lista.get(0).get("articulos").asInt()).isEqualTo(2);
        assertThat(lista.get(1).get("nombre").asText()).isEqualTo("Cables y fichas");
        assertThat(categorias(taller())).isEmpty();
    }

    @Test
    void theOnlyArticleOfACategoryCanChangeItsSpelling() throws Exception {
        String t = taller();
        long id = crear(t, "Funda", "fundas").get("id").asLong();
        assertThat(node(authPut("/api/inventario/" + id, t, json(cuerpo("Funda", "Fundas"))).andExpect(status().isOk()))
                .get("categoria").asText()).isEqualTo("Fundas");
    }

    @Test
    void aPageThatDoesNotKnowTheFieldKeepsItAndAnExplicitNullClearsIt() throws Exception {
        String t = taller();
        long id = crear(t, "Funda", "Fundas").get("id").asLong();
        authPut("/api/inventario/" + id, t, json(cuerpo("Funda lisa", null))).andExpect(status().isOk());
        assertThat(leer(t, id).get("categoria").asText()).isEqualTo("Fundas");

        Map<String, Object> vacia = cuerpo("Funda lisa", null);
        vacia.put("categoria", null);
        authPut("/api/inventario/" + id, t, json(vacia)).andExpect(status().isOk());
        assertThat(leer(t, id).get("categoria").isNull()).isTrue();
    }

    @Test
    void severalArticlesAreCategorisedAtOnceAndOnlyInTheirWorkshop() throws Exception {
        String t = taller();
        String otro = taller();
        long a = crear(t, "Funda A", null).get("id").asLong();
        long b = crear(t, "Funda B", null).get("id").asLong();
        long ajeno = crear(otro, "Funda C", null).get("id").asLong();

        JsonNode hecho = node(authPut("/api/inventario/categorias", t,
                json(Map.of("articuloIds", List.of(a, b, ajeno), "categoria", " Fundas "))).andExpect(status().isOk()));
        assertThat(hecho.get("actualizados").asInt()).isEqualTo(2);
        assertThat(hecho.get("categoria").asText()).isEqualTo("Fundas");
        assertThat(leer(t, a).get("categoria").asText()).isEqualTo("Fundas");
        assertThat(leer(t, a).get("stock").asInt()).isEqualTo(5);
        assertThat(leer(otro, ajeno).get("categoria").isNull()).isTrue();

        Map<String, Object> quitar = new HashMap<>(Map.of("articuloIds", List.of(a)));
        quitar.put("categoria", null);
        authPut("/api/inventario/categorias", t, json(quitar)).andExpect(status().isOk());
        assertThat(leer(t, a).get("categoria").isNull()).isTrue();
    }

    @Test
    void theOnesWithoutACategoryCanBeListedAlone() throws Exception {
        String t = taller();
        crear(t, "Funda A", "Fundas");
        crear(t, "Funda B", null);
        crear(t, "Cable", null);
        JsonNode pagina = node(authGet("/api/inventario?sinCategoria=true&q=funda", t).andExpect(status().isOk()));
        assertThat(pagina.get("content")).hasSize(1);
        assertThat(pagina.at("/content/0/nombre").asText()).isEqualTo("Funda B");
        assertThat(node(authGet("/api/inventario", t).andExpect(status().isOk())).get("content")).hasSize(3);
    }

    @Test
    void theLimitsAreRefused() throws Exception {
        String t = taller();
        authPost("/api/inventario", t, json(cuerpo("X", "a".repeat(41)))).andExpect(status().isBadRequest());
        authPut("/api/inventario/categorias", t, json(Map.of("articuloIds", List.of(), "categoria", "X")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void withoutProTheCategoriesAreReadButNotChanged() throws Exception {
        String u = UUID.randomUUID().toString();
        String t = registrar("Taller Free " + u, "categoria-free-" + u + "@test.com");
        activarPro(t);
        long id = crear(t, "Funda", "Fundas").get("id").asLong();
        configurarSuscripcion(t, PlanType.FREE, EstadoSuscripcion.ACTIVA);
        assertThat(categorias(t)).hasSize(1);
        authPut("/api/inventario/categorias", t, json(Map.of("articuloIds", List.of(id), "categoria", "Otra")))
                .andExpect(status().isPaymentRequired());
    }
}
