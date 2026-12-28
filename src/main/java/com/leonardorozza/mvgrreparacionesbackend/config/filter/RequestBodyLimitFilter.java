package com.leonardorozza.mvgrreparacionesbackend.config.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ApiError;
import com.leonardorozza.mvgrreparacionesbackend.solicitudes.ConsumerRequestController;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.regex.Pattern;

/**
 * Bounds every request body before anything is parsed. Neither Tomcat nor Jackson limits a JSON body to a size this
 * application can afford: a few dozen of about 20 MB, sent without an account, exhausted its memory.
 */
@Component
public class RequestBodyLimitFilter extends OncePerRequestFilter {
    /** Routes open without an account only take a handful of short fields. */
    static final int PUBLIC_BYTES = 16 * 1024;
    /** The largest legitimate body, a quote with 50 items, stays well below this. */
    static final int BYTES = 128 * 1024;
    private static final Pattern PHOTO_CONTENT = Pattern.compile("/api/reparaciones/[0-9]+/cargas-foto/[0-9a-fA-F-]{36}/contenido");
    private static final Pattern ARTICLE_IMPORT = Pattern.compile("/api/inventario/importacion(?:/lectura|/revision)?");
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = RoutedPath.of(request);
        if ("POST".equals(request.getMethod())) return ARTICLE_IMPORT.matcher(path).matches();
        if (!"PUT".equals(request.getMethod())) return false;
        // The photo controller and spring.servlet.multipart (payment QR, article import) enforce their own limits.
        return PHOTO_CONTENT.matcher(path).matches() || path.equals("/api/taller/datos-cobro/qr");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = RoutedPath.of(request);
        int limit = path.startsWith("/api/auth/") || path.startsWith("/api/seguimiento/")
                || path.startsWith("/api/pagos/webhook") || path.equals(ConsumerRequestController.PATH) ? PUBLIC_BYTES : BYTES;
        if (request.getContentLengthLong() > limit) {
            refuse(request, response);
            return;
        }
        var bounded = new BoundedRequest(request, limit);
        try {
            chain.doFilter(bounded, response);
        } catch (IOException | ServletException | RuntimeException failure) {
            // Only reachable without a declared length; Spring MVC normally answers 400 by itself.
            if (!bounded.exceeded || response.isCommitted()) throw failure;
            response.resetBuffer();
            refuse(request, response);
        }
    }

    private void refuse(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.CONTENT_TOO_LARGE.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(), new ApiError(LocalDateTime.now(), HttpStatus.CONTENT_TOO_LARGE.value(),
                "Solicitud demasiado grande", "Los datos enviados son demasiado grandes.", request.getRequestURI(),
                "SOLICITUD_DEMASIADO_GRANDE", null));
    }

    private static final class BoundedRequest extends HttpServletRequestWrapper {
        private final int limit;
        private boolean exceeded;
        private ServletInputStream body;

        BoundedRequest(HttpServletRequest request, int limit) {
            super(request);
            this.limit = limit;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (body == null) body = new BoundedStream(super.getInputStream());
            return body;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            Charset charset = getCharacterEncoding() == null ? StandardCharsets.UTF_8 : Charset.forName(getCharacterEncoding());
            return new BufferedReader(new InputStreamReader(getInputStream(), charset));
        }

        private final class BoundedStream extends ServletInputStream {
            private final ServletInputStream source;
            private int total;

            BoundedStream(ServletInputStream source) { this.source = source; }

            @Override
            public int read() throws IOException {
                int value = source.read();
                if (value != -1) count(1);
                return value;
            }

            @Override
            public int read(byte[] target, int offset, int length) throws IOException {
                int count = source.read(target, offset, length);
                if (count > 0) count(count);
                return count;
            }

            private void count(int bytes) throws IOException {
                total += bytes;
                if (total > limit) {
                    exceeded = true;
                    throw new IOException("Request body over the limit");
                }
            }

            @Override public boolean isFinished() { return source.isFinished(); }
            @Override public boolean isReady() { return source.isReady(); }
            @Override public void setReadListener(ReadListener listener) { source.setReadListener(listener); }
        }
    }
}
