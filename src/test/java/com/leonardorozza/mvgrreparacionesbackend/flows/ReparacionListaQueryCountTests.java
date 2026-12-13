package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Las listas de órdenes no hacen una consulta por fila: la cantidad de sentencias no depende del tamaño de
 * la página (equipo, cliente y técnico vienen en la consulta; fotos y repuestos se cargan en lote).
 */
@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class ReparacionListaQueryCountTests extends IntegrationTestBase {

    @Autowired EntityManagerFactory entityManagerFactory;

    @Test
    void laListaUsaLaMismaCantidadDeConsultasSinImportarCuantasFilasTrae() throws Exception {
        String t = registrar("Taller Count", "count@test.com");
        activarPro(t);
        for (int i = 0; i < 10; i++) {
            long equipo = node(authPost("/api/reparaciones/ingreso-rapido", t, json(Map.of(
                    "clienteNombre", "C" + i, "clienteTelefono", "1190" + (100 + i),
                    "equipoMarca", "M", "equipoModelo", "X", "descripcionProblema", "falla")))
                    .andExpect(status().isCreated())).get("equipoId").asLong();
            long reparacion = node(authPost("/api/reparaciones", t, json(Map.of(
                    "equipoId", equipo, "descripcionProblema", "otra",
                    "fotos", List.of(Map.of("url", "https://x/" + i + "a.jpg"), Map.of("url", "https://x/" + i + "b.jpg")))))
                    .andExpect(status().isCreated())).get("id").asLong();
            authPost("/api/repuestos", t, json(Map.of(
                    "nombre", "Pieza", "precio", 100, "reparacionId", reparacion, "cantidad", 1)))
                    .andExpect(status().isCreated());
        }

        long conTres = consultas("/api/reparaciones?size=3", t);
        long conDiez = consultas("/api/reparaciones?size=20", t);

        assertThat(conDiez).as("consultas con 20 filas vs 3 filas").isEqualTo(conTres);
        assertThat(conDiez).isLessThanOrEqualTo(12);
    }

    private long consultas(String url, String token) throws Exception {
        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        authGet(url, token).andExpect(status().isOk());   // calienta caches de metadatos
        stats.clear();
        authGet(url, token).andExpect(status().isOk());
        long count = stats.getPrepareStatementCount();
        System.out.println("QUERYCOUNT " + url + " = " + count);
        return count;
    }
}
