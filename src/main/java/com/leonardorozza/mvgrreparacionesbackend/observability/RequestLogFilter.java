package com.leonardorozza.mvgrreparacionesbackend.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.event.Level;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.DisconnectedClientHelper;

import java.io.IOException;

/**
 * Gives every request a support code, returns it in the answer and closes the request with one line.
 * It goes before security, so that a refused request has a code too.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLogFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Support-Code";
    private static final Logger LOG = LoggerFactory.getLogger(RequestLogFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long started = System.nanoTime();
        String code = SupportCode.next();
        LogContext.clear();
        MDC.put(LogContext.SUPPORT_CODE, code);
        response.setHeader(HEADER, code);
        boolean failed = true;
        try {
            chain.doFilter(request, response);
            failed = false;
        } catch (ServletException | IOException | RuntimeException failure) {
            if (DisconnectedClientHelper.isClientDisconnectedException(failure))
                LOG.info("El cliente cortó la conexión en {}", RequestRoute.of(request));
            else LOG.error("Error no controlado en {}", RequestRoute.of(request), failure);
            throw failure;
        } finally {
            close(request, failed ? HttpServletResponse.SC_INTERNAL_SERVER_ERROR : response.getStatus(),
                    (System.nanoTime() - started) / 1_000_000);
            LogContext.clear();
        }
    }

    private static void close(HttpServletRequest request, int status, long durationMs) {
        String route = RequestRoute.of(request);
        if (status < 400 && ("OPTIONS".equals(request.getMethod()) || route.startsWith("/actuator/health"))) return;
        var line = LOG.atLevel(status >= 500 ? Level.WARN : Level.INFO)
                .addKeyValue("method", request.getMethod())
                .addKeyValue("route", route)
                .addKeyValue("status", status)
                .addKeyValue("durationMs", durationMs);
        Object errorCode = request.getAttribute(ApiErrorCodeAdvice.ATTRIBUTE);
        if (errorCode != null) line = line.addKeyValue("errorCode", errorCode);
        line.log("{} {} {} en {} ms", request.getMethod(), route, status, durationMs);
    }
}
