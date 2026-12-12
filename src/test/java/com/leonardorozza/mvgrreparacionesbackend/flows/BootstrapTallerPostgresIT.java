package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F10: en una instalación nueva (base vacía), el taller que crea {@code DataLoader} tiene que poder
 * cargar reparaciones. El contexto arranca contra una base vacía, así que el loader corre de verdad.
 */
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class BootstrapTallerPostgresIT extends IntegrationTestBase {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("bootstrap_taller")
            .withUsername("synthetic_owner").withPassword("synthetic_password");

    @Value("${admin.email}") private String adminEmail;
    @Value("${admin.password}") private String adminPassword;

    @DynamicPropertySource
    static void configurePostgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.PostgreSQLDialect");
    }

    @Test
    void elAdminDeUnaInstalacionNuevaPuedeCrearReparaciones() throws Exception {
        String token = login(adminEmail, adminPassword);

        authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", "Primer cliente", "clienteTelefono", "1155500501",
                "equipoMarca", "Samsung", "equipoModelo", "A54", "descripcionProblema", "Pantalla rota")))
                .andExpect(status().isCreated());

        var suscripcion = node(authGet("/api/suscripcion", token).andExpect(status().isOk()));
        assertThat(suscripcion.toString()).contains("TRIAL");
    }
}
