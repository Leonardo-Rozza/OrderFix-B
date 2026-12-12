package com.leonardorozza.mvgrreparacionesbackend.exceptions;

import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.DataException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * F6: una violación de integridad se informa por su causa real (SQLState), no siempre como duplicado.
 * Las cadenas de causas imitan las que producen Hibernate + el driver, tanto PostgreSQL como H2.
 */
class IntegrityErrorMappingTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private final MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/api/reparaciones/1");

    private ResponseEntity<ApiError> handle(Throwable cause) {
        request.setRequestURI("/api/reparaciones/1");
        return handler.handleDataIntegrity(new DataIntegrityViolationException("could not execute statement", cause), request);
    }

    @Test
    void unaViolacionDeUnicidadEsUnDuplicadoConElMensajeDeSiempre() {
        var cause = new ConstraintViolationException("duplicate",
                new SQLException("duplicate key value violates unique constraint", "23505"), "uk_clientes_taller_telefono");

        var response = handle(cause);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().getCode()).isEqualTo("DATO_DUPLICADO");
        assertThat(response.getBody().getMessage())
                .isEqualTo("Ya existe un registro con esos datos (verificá teléfono o email).");
    }

    @Test
    void unTextoMasLargoQueLaColumnaEsUn400ConSuCodigo() {
        var cause = new DataException("value too long",
                new SQLException("value too long for type character varying(255)", "22001"));

        var response = handle(cause);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().getCode()).isEqualTo("VALOR_DEMASIADO_LARGO");
        assertThat(response.getBody().getMessage()).doesNotContain("Ya existe");
    }

    @Test
    void cualquierOtraViolacionEsUnConflictoNeutro() {
        for (String state : new String[]{"23503", "23502", "23514", "22003"}) {
            var response = handle(new ConstraintViolationException("x", new SQLException("boom", state), "c"));

            assertThat(response.getStatusCode()).as(state).isEqualTo(HttpStatus.CONFLICT);
            assertThat(response.getBody().getCode()).as(state).isEqualTo("DATOS_INVALIDOS");
            assertThat(response.getBody().getMessage()).as(state).doesNotContain("Ya existe", "teléfono");
        }
    }

    @Test
    void sinSqlStateTambienEsNeutro() {
        var response = handle(new RuntimeException("sin detalle"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().getCode()).isEqualTo("DATOS_INVALIDOS");
    }

    @Test
    void detectaElSqlStateEnCualquierNivelDeLaCadena() {
        var driver = new SQLException("too long", "22001");
        var envuelta = new RuntimeException("wrapper", new IllegalStateException("otra capa", driver));

        assertThat(handle(envuelta).getBody().getCode()).isEqualTo("VALOR_DEMASIADO_LARGO");
    }

    @Test
    void elMensajeDelMotorNoDecideLaClasificacion() {
        // Un texto que "parece" duplicado pero con estado de truncamiento sigue siendo truncamiento.
        var cause = new SQLException("duplicate key value violates unique constraint", "22001");

        assertThat(handle(cause).getBody().getCode()).isEqualTo("VALOR_DEMASIADO_LARGO");
    }
}
