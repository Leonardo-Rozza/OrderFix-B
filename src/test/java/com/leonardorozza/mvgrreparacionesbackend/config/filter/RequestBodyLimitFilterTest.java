package com.leonardorozza.mvgrreparacionesbackend.config.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/** A few dozen huge bodies, sent without an account, used to exhaust the memory of the whole application. */
class RequestBodyLimitFilterTest {
    private final RequestBodyLimitFilter filter = new RequestBodyLimitFilter();
    private int read = -1;
    private final FilterChain reader = (request, response) -> read = request.getInputStream().readAllBytes().length;

    @ParameterizedTest
    @CsvSource({"/api/auth/login,16384", "/api/pagos/webhook,16384", "/api/seguimiento/ABC/presupuesto/aprobar,16384",
            "/api/%61uth/login,16384", "/api/clientes,131072", "/api/reparaciones/1/presupuestos,131072"})
    void acceptsTheLimitAndRefusesOneByteMoreWithoutReadingIt(String path, int limit) throws Exception {
        assertThat(send(request("POST", path, limit), reader).getStatus()).isEqualTo(200);
        assertThat(read).isEqualTo(limit);
        read = -1;

        var refused = send(request("POST", path, limit + 1), reader);
        assertThat(refused.getStatus()).isEqualTo(413);
        assertThat(refused.getContentAsString()).contains("\"code\":\"SOLICITUD_DEMASIADO_GRANDE\"");
        assertThat(read).isEqualTo(-1);
    }

    @Test
    void aBodyOfUndeclaredLengthStopsAtTheLimit() throws Exception {
        for (FilterChain chain : new FilterChain[]{reader, (request, response) -> {
            while (request.getInputStream().read() != -1) read++;
        }, (request, response) -> request.getReader().lines().count()}) {
            assertThat(send(undeclared("/api/auth/login", 16_385), chain).getStatus()).isEqualTo(413);
        }
        assertThat(send(undeclared("/api/auth/login", 16_384), reader).getStatus()).isEqualTo(200);
        assertThat(read).isEqualTo(16_384);
    }

    @Test
    void onlyThePhotoContentAndMultipartKeepTheirOwnLargerLimits() throws Exception {
        String photo = "/api/reparaciones/12/cargas-foto/0f8fad5b-d9cb-469f-a165-70867728950e/contenido";
        assertThat(send(request("PUT", photo, 200_000), reader).getStatus()).isEqualTo(200);
        assertThat(send(request("POST", photo, 200_000), reader).getStatus()).isEqualTo(413);
        assertThat(send(request("PUT", photo + "/x", 200_000), reader).getStatus()).isEqualTo(413);

        var qr = request("PUT", "/api/taller/datos-cobro/qr", 200_000);
        qr.setContentType("multipart/form-data; boundary=x");
        assertThat(send(qr, reader).getStatus()).isEqualTo(200);
        for (String step : new String[]{"", "/lectura", "/revision"}) {
            assertThat(send(request("POST", "/api/inventario/importacion" + step, 1_000_000), reader).getStatus()).isEqualTo(200);
        }
        assertThat(send(request("POST", "/api/inventario/importacion/otra", 200_000), reader).getStatus()).isEqualTo(413);
        var disguised = request("POST", "/api/auth/login", 200_000);
        disguised.setContentType("multipart/form-data; boundary=x");
        assertThat(send(disguised, reader).getStatus()).isEqualTo(413);
    }

    private MockHttpServletResponse send(HttpServletRequest request, FilterChain chain) throws Exception {
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    private static MockHttpServletRequest request(String method, String path, int bytes) {
        var request = new MockHttpServletRequest(method, path);
        request.setContentType("application/json");
        request.setContent(new byte[bytes]);
        return request;
    }

    private static MockHttpServletRequest undeclared(String path, int bytes) throws IOException {
        var request = new MockHttpServletRequest("POST", path) {
            @Override public int getContentLength() { return -1; }
            @Override public long getContentLengthLong() { return -1; }
        };
        request.setContentType("application/json");
        request.setContent(new byte[bytes]);
        return request;
    }
}
