package com.leonardorozza.mvgrreparacionesbackend.flows;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** "Avisar al cliente": the wa.me link carries the number completed for WhatsApp (D6). */
class WhatsappLinkTests extends IntegrationTestBase {

    private JsonNode link(String token, String telefono) throws Exception {
        JsonNode ingreso = node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", telefono,
                "equipoMarca", "M", "equipoModelo", "X", "descripcionProblema", "z")))
                .andExpect(status().isCreated()));
        long id = ingreso.get("reparacion").get("id").asLong();
        return node(authGet("/api/reparaciones/" + id + "/whatsapp", token).andExpect(status().isOk()));
    }

    @Test
    void localArgentineNumberIsCompletedInUrlAndTel() throws Exception {
        String t = registrar("Taller Wa Link", "wa-link@test.com");
        JsonNode r = link(t, "011 15 4555-0199");
        assertThat(r.get("telefono").asText()).isEqualTo("5491145550199");
        assertThat(r.get("url").asText()).startsWith("https://wa.me/5491145550199?text=");
    }

    @Test
    void numberWithoutAreaCodeFallsBackToTheDigitsAsTyped() throws Exception {
        String t = registrar("Taller Wa Raw", "wa-raw@test.com");
        JsonNode r = link(t, "4555-0199");
        assertThat(r.get("telefono").asText()).isEqualTo("45550199");
        assertThat(r.get("url").asText()).startsWith("https://wa.me/45550199?text=");
    }
}
