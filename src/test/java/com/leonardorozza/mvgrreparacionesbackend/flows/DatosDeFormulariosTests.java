package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What the forms may store: text in texts, numbers in numbers. */
class DatosDeFormulariosTests extends IntegrationTestBase {

    private static Map<String, Object> con(Map<String, Object> base, String campo, Object valor) {
        Map<String, Object> copia = new HashMap<>(base);
        copia.put(campo, valor);
        return copia;
    }

    private static Map<String, Object> ingreso() {
        return Map.of("clienteNombre", "Ana", "clienteTelefono", "1155550000", "equipoMarca", "Samsung",
                "equipoModelo", "A10", "descripcionProblema", "Pantalla rota");
    }

    @Test
    void anOrderRefusesEmojisInEachOfItsTextsAndNamesTheField() throws Exception {
        String admin = registrar("Taller Emojis", "datos-emojis@test.com");
        for (String campo : List.of("clienteNombre", "clienteApellido", "equipoMarca", "equipoModelo", "descripcionProblema",
                "patronDesbloqueo", "pinDesbloqueo", "accesorios", "condicionesIngreso", "observaciones", "garantiaCondiciones")) {
            authPost("/api/reparaciones/ingreso-rapido", admin, json(con(ingreso(), campo, "Hola 📱")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDACION_FALLIDA"))
                    .andExpect(jsonPath("$.details.campos." + campo).value(containsString("sin emojis")));
        }
    }

    @Test
    void longBlanksAndInvisibleCharactersAreNotStored() throws Exception {
        String admin = registrar("Taller Blancos", "datos-blancos@test.com");
        Map<String, Object> datos = con(con(con(ingreso(), "clienteNombre", "  Ana\u0000      María\u200B "),
                "observaciones", "Golpe   en la esquina\n\n\n\n\nSin tapa  "), "pinDesbloqueo", "12  34");

        JsonNode orden = node(authPost("/api/reparaciones/ingreso-rapido", admin, json(datos)).andExpect(status().isCreated()));

        authGet("/api/clientes/" + orden.get("clienteId").asLong(), admin).andExpect(jsonPath("$.nombre").value("Ana María"));
        JsonNode detalle = node(authGet("/api/reparaciones/" + orden.at("/reparacion/id").asLong(), admin));
        assertThat(detalle.findValue("observaciones").asText()).isEqualTo("Golpe en la esquina\n\nSin tapa");
        assertThat(detalle.findValue("pinDesbloqueo").asText()).as("a PIN is kept as written").isEqualTo("12  34");
    }

    @Test
    void aTextMadeOnlyOfInvisibleCharactersIsEmpty() throws Exception {
        String admin = registrar("Taller Vacios", "datos-vacios@test.com");

        authPost("/api/reparaciones/ingreso-rapido", admin, json(con(ingreso(), "clienteNombre", "\u200B \u200B")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.campos.clienteNombre").exists());
    }

    @Test
    void numbersComeAsNumbersAndTextsAsTexts() throws Exception {
        String admin = registrar("Taller Tipos", "datos-tipos@test.com");
        activarPro(admin);
        Map<String, Object> articulo = Map.of("nombre", "Funda", "precio", 100);
        for (String campo : List.of("precio", "costo", "stock", "stockMinimo")) {
            for (Object valor : List.of("12", "", "doce", true)) {
                authPost("/api/inventario", admin, json(con(articulo, campo, valor)))
                        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CUERPO_INVALIDO"));
            }
        }
        for (Object valor : List.of(12345, 1.5, true, List.of("Funda"))) {
            authPost("/api/inventario", admin, json(con(articulo, "nombre", valor)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CUERPO_INVALIDO"));
        }
        authPost("/api/inventario", admin, json(articulo)).andExpect(status().isCreated());
    }

    @Test
    void theStockHasALimitThatSeveralAdjustmentsCannotPass() throws Exception {
        String admin = registrar("Taller Stock", "datos-stock@test.com");
        activarPro(admin);
        authPost("/api/inventario", admin, json(Map.of("nombre", "Funda", "precio", 1, "stock", 1_000_001)))
                .andExpect(status().isBadRequest());
        long id = node(authPost("/api/inventario", admin, json(Map.of("nombre", "Funda", "precio", 1, "stock", 999_999)))
                .andExpect(status().isCreated())).get("id").asLong();

        authPost("/api/inventario/" + id + "/ajuste", admin, json(Map.of("delta", 2_000_000_000))).andExpect(status().isBadRequest());
        authPost("/api/inventario/" + id + "/ajuste", admin, json(Map.of("delta", 2))).andExpect(status().isBadRequest());
        authPost("/api/inventario/" + id + "/ajuste", admin, json(Map.of("delta", 1))).andExpect(status().isOk());
        authGet("/api/inventario/" + id, admin).andExpect(jsonPath("$.stock").value(1_000_000));
    }

    @Test
    void signingUpAsksForARealPhoneButNotForAnyPhone() throws Exception {
        Map<String, Object> alta = Map.of("nombreTaller", "Taller Alta", "nombreAdmin", "Leo", "email", "datos-alta@test.com",
                "password", "secret123", "documentosAceptados", documentos());
        for (String telefono : List.of("no tengo", "123", "11 5555 📱")) {
            mvc.perform(post("/api/auth/register").contentType(APPLICATION_JSON).content(json(con(alta, "telefonoTaller", telefono))))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.details.campos.telefonoTaller").exists());
        }
        mvc.perform(post("/api/auth/register").contentType(APPLICATION_JSON).content(json(con(alta, "telefonoTaller", " "))))
                .andExpect(status().isCreated());
    }

    @Test
    void searchingWithInvisibleCharactersFindsTheSame() throws Exception {
        String admin = registrar("Taller Busca", "datos-busca@test.com");
        long id = node(authPost("/api/reparaciones/ingreso-rapido", admin, json(ingreso()))
                .andExpect(status().isCreated())).at("/reparacion/id").asLong();
        authPost("/api/repuestos", admin, json(Map.of("nombre", "Pantalla de Ana", "precio", 1, "reparacionId", id)))
                .andExpect(status().isCreated());

        for (String lista : List.of("/api/clientes", "/api/reparaciones", "/api/repuestos")) {
            mvc.perform(get(lista).param("q", "\u0000 ana \u200B").header("Authorization", "Bearer " + admin))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(1));
        }
    }

    @Test
    void aCollectionRetriedWithTheSameTextIsTheSameOne() throws Exception {
        String admin = registrar("Taller Reintento", "datos-reintento@test.com");
        long id = node(authPost("/api/reparaciones/ingreso-rapido", admin, json(con(ingreso(), "precioEstimado", 1000)))
                .andExpect(status().isCreated())).at("/reparacion/id").asLong();
        String cobro = json(Map.of("operacionId", UUID.randomUUID(), "monto", 100, "metodo", "EFECTIVO",
                "referencia", "  seña   de  Ana ", "observaciones", "uno  \n\n\n\n dos"));

        long primero = node(authPost("/api/reparaciones/" + id + "/cobros", admin, cobro).andExpect(status().is2xxSuccessful())).get("id").asLong();
        long segundo = node(authPost("/api/reparaciones/" + id + "/cobros", admin, cobro).andExpect(status().is2xxSuccessful())).get("id").asLong();

        assertThat(segundo).isEqualTo(primero);
    }

    private List<Long> documentos() throws Exception {
        return node(mvc.perform(get("/api/legales/documentos"))).findValues("id").stream().map(JsonNode::asLong).toList();
    }
}
