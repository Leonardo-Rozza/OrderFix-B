package com.leonardorozza.mvgrreparacionesbackend.config.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ApiError;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.regex.Pattern;

/**
 * Tells the requests that came through our Cloudflare zone from the rest, by a secret header that Cloudflare adds.
 * Its address ranges prove nothing: any Cloudflare customer can reach the host from them. It goes right after the
 * request log, so that a refused call leaves a line too.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class EdgeFilter extends OncePerRequestFilter {

    static final String SECRET_HEADER = "X-OrdenFix-Edge";
    static final String VERIFIED_HEADER = "X-Edge-Verified";
    static final String VISITOR_HEADER = "CF-Connecting-IP";
    /** Only set here, after checking the secret: a client cannot send a request attribute. */
    static final String VISITOR_ATTRIBUTE = EdgeFilter.class.getName() + ".visitor";
    private static final int MIN_SECRET_LENGTH = 32;
    /** The host calls it from inside, without Cloudflare. */
    private static final Pattern HEALTH = Pattern.compile("/actuator/health(?:/liveness|/readiness)?");

    private final byte[] secret;
    private final boolean required;
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();

    public EdgeFilter(@Value("${security.edge.shared-secret:}") String secret,
                      @Value("${security.edge.required:false}") boolean required) {
        String value = secret == null ? "" : secret.trim();
        if (!value.isEmpty() && value.length() < MIN_SECRET_LENGTH)
            throw new IllegalStateException("EDGE_SHARED_SECRET debe tener al menos " + MIN_SECRET_LENGTH + " caracteres.");
        if (required && value.isEmpty())
            throw new IllegalStateException("EDGE_REQUIRED=true necesita EDGE_SHARED_SECRET.");
        this.secret = value.getBytes(StandardCharsets.UTF_8);
        this.required = required;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (verified(request)) {
            response.setHeader(VERIFIED_HEADER, "true");
            var visitors = Collections.list(request.getHeaders(VISITOR_HEADER));
            if (visitors.size() == 1) request.setAttribute(VISITOR_ATTRIBUTE, visitors.getFirst().trim());
        } else if (required && !HEALTH.matcher(request.getRequestURI()).matches()) {
            refuse(request, response);
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean verified(HttpServletRequest request) {
        String sent = request.getHeader(SECRET_HEADER);
        return secret.length > 0 && sent != null && MessageDigest.isEqual(secret, sent.getBytes(StandardCharsets.UTF_8));
    }

    private void refuse(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(), new ApiError(LocalDateTime.now(), HttpStatus.FORBIDDEN.value(),
                "Acceso no permitido", "Esta dirección no recibe pedidos directos.", request.getRequestURI(),
                "ACCESO_DIRECTO_NO_PERMITIDO", null));
    }
}
