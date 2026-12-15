package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.GlobalExceptionHandler;
import com.leonardorozza.mvgrreparacionesbackend.clientes.persistence.Cliente;
import com.leonardorozza.mvgrreparacionesbackend.clientes.persistence.ClienteRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.TallerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Las reglas de Reparaciones contra el esquema migrado de PostgreSQL (consultas en lote, borrado) y
 * la clasificación de errores de integridad con los SQLState reales del driver de producción.
 */
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ReparacionPostgresIT extends ReparacionReglasTests {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("reparacion_reglas")
            .withUsername("synthetic_owner").withPassword("synthetic_password");

    @Autowired private ClienteRepository clientes;
    @Autowired private TallerRepository talleres;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private GlobalExceptionHandler handler;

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

    private Cliente cliente(long tallerId, String apellido, String telefono) {
        Cliente c = new Cliente();
        c.setNombre("Nombre");
        c.setApellido(apellido);
        c.setTelefono(telefono);
        c.setTaller(talleres.getReferenceById(tallerId));
        return c;
    }

    private long tallerDe(String token) throws Exception {
        String payload = new String(java.util.Base64.getUrlDecoder().decode(token.split("\\.")[1]));
        return om.readTree(payload).get("tallerId").asLong();
    }

    private DataIntegrityViolationException guardar(Cliente cliente) {
        Throwable failure = catchThrowable(() -> new TransactionTemplate(transactionManager)
                .executeWithoutResult(tx -> clientes.saveAndFlush(cliente)));
        assertThat(failure).isInstanceOf(DataIntegrityViolationException.class);
        return (DataIntegrityViolationException) failure;
    }

    @Test
    void unTextoQueNoEntraEnLaColumnaEsUn400ConSuCodigoEnPostgres() throws Exception {
        String t = registrar("Taller PG Largo", "pg-largo@test.com");

        var response = handler.handleDataIntegrity(
                guardar(cliente(tallerDe(t), "x".repeat(61), "1155500401")), new MockHttpServletRequest("PUT", "/api/x"));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().getCode()).isEqualTo("VALOR_DEMASIADO_LARGO");
    }

    @Test
    void unaViolacionDeUnicidadEsUn409DuplicadoEnPostgres() throws Exception {
        String t = registrar("Taller PG Dup", "pg-dup@test.com");
        long taller = tallerDe(t);
        clientes.saveAndFlush(cliente(taller, "Uno", "1155500402"));

        var response = handler.handleDataIntegrity(
                guardar(cliente(taller, "Dos", "1155500402")), new MockHttpServletRequest("POST", "/api/x"));

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody().getCode()).isEqualTo("DATO_DUPLICADO");
    }

    @Test
    void unaViolacionDeNotNullNoSeInformaComoDuplicadoEnPostgres() throws Exception {
        String t = registrar("Taller PG Null", "pg-null@test.com");
        Cliente sinNombre = cliente(tallerDe(t), "Apellido", "1155500403");
        sinNombre.setNombre(null);

        var response = handler.handleDataIntegrity(guardar(sinNombre), new MockHttpServletRequest("POST", "/api/x"));

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody().getCode()).isEqualTo("DATOS_INVALIDOS");
        assertThat(response.getBody().getMessage()).doesNotContain("Ya existe");
    }

    @Test
    void elEmailDuplicadoPorHttpEsUn409ConSuCodigoEnPostgres() throws Exception {
        String t = registrar("Taller PG Email", "pg-email@test.com");
        authPost("/api/clientes", t, json(Map.of("nombre", "A", "apellido", "B", "telefono", "1155500404",
                "email", "mismo@test.com"))).andExpect(status().isOk());
        long otro = idOf(authPost("/api/clientes", t, json(Map.of("nombre", "C", "apellido", "D",
                "telefono", "1155500405"))).andExpect(status().isOk()));

        var body = node(authPut("/api/clientes/" + otro, t, json(Map.of("nombre", "C", "apellido", "D",
                "telefono", "1155500405", "email", "mismo@test.com"))).andExpect(status().isConflict()));
        assertThat(body.get("code").asText()).isEqualTo("CLIENTE_EMAIL_DUPLICADO");
    }
}
