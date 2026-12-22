package com.leonardorozza.mvgrreparacionesbackend.config.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leonardorozza.mvgrreparacionesbackend.controller.AccountAccessExitController;
import com.leonardorozza.mvgrreparacionesbackend.config.security.RateLimitProperties;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ApiError;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.RequestPath;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class PublicEndpointRateLimitFilter extends OncePerRequestFilter {

    private final RateLimitProperties properties;
    private final Clock clock;
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final Map<String, SlidingWindow> windows = new ConcurrentHashMap<>();
    private final AtomicLong requestsSeen = new AtomicLong();
    private final TrustedProxyClientAddressResolver addressResolver;

    @Autowired
    public PublicEndpointRateLimitFilter(RateLimitProperties properties, Clock clock) {
        this.properties = properties;
        this.addressResolver = new TrustedProxyClientAddressResolver(properties.getTrustedProxyCidrs());
        this.clock = clock;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !properties.isEnabled() || policy(request) == null;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        Policy policy = policy(request);
        if (policy == null) {
            filterChain.doFilter(request, response);
            return;
        }

        if (isPersonalAccessExit(request)) response.setHeader("Cache-Control", "private, no-store");
        long now = clock.millis();
        String key = policy.name() + ':' + clientAddress(request);
        SlidingWindow window = windows.computeIfAbsent(key, ignored -> new SlidingWindow());
        Decision decision = window.acquire(now, policy.limit().getWindow().toMillis(),
                policy.limit().getRequests());

        response.setHeader("X-RateLimit-Limit", String.valueOf(policy.limit().getRequests()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(decision.remaining()));
        if (!decision.allowed()) {
            response.setHeader("Retry-After", String.valueOf(decision.retryAfterSeconds()));
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(response.getOutputStream(), new ApiError(
                    LocalDateTime.now(clock),
                    HttpStatus.TOO_MANY_REQUESTS.value(),
                    "Demasiadas solicitudes",
                    "Se alcanzó el límite temporal de solicitudes. Reintentá más tarde.",
                    request.getRequestURI()));
            cleanupOccasionally(now);
            return;
        }

        cleanupOccasionally(now);
        filterChain.doFilter(request, response);
    }

    private Policy policy(HttpServletRequest request) {
        String path = routedPath(request);
        if ("GET".equals(request.getMethod()) && isPublicConsentDocument(path)) {
            return new Policy("public-consent-documents", properties.getPublicTrackingRead());
        }
        if (isPersonalAccessExit(request)) {
            return new Policy("personal-access-exit", properties.getAccountRecovery());
        }
        String method = request.getMethod();
        if ("POST".equals(method) && "/api/auth/login".equals(path)) {
            return new Policy("login", properties.getLogin());
        }
        if ("POST".equals(method) && "/api/auth/google".equals(path)) {
            return new Policy("google", properties.getGoogle());
        }
        if ("POST".equals(method) && "/api/auth/register".equals(path)) {
            return new Policy("register", properties.getRegister());
        }
        if ("POST".equals(method) && (path.startsWith("/api/auth/password/")
                || path.startsWith("/api/auth/verificar-email")
                || path.equals("/api/auth/invitacion/aceptar")
                || path.equals("/api/cuenta/password"))) {
            return new Policy("account", properties.getAccountRecovery());
        }
        if (path.startsWith("/api/seguimiento/") && "GET".equals(method)) {
            return new Policy("tracking-read", properties.getPublicTrackingRead());
        }
        if (path.startsWith("/api/seguimiento/") && "POST".equals(method)) {
            return new Policy("tracking-action", properties.getPublicTrackingAction());
        }
        if ("POST".equals(method) && "/api/pagos/webhook".equals(path)) {
            return new Policy("mp-webhook", properties.getMercadoPagoWebhook());
        }
        return null;
    }

    private static boolean isPublicConsentDocument(String path) {
        return path != null && (path.equals("/api/legales/documentos") || path.startsWith("/api/legales/documentos/"));
    }

    private static boolean isPersonalAccessExit(HttpServletRequest request) {
        return "POST".equals(request.getMethod()) && AccountAccessExitController.PATH.equals(routedPath(request));
    }

    /** The path as Spring MVC matches it. The raw URI would let "/api/auth/%6Cogin" reach the login without a limit. */
    private static String routedPath(HttpServletRequest request) {
        var path = new StringBuilder();
        for (PathContainer.Element element : RequestPath.parse(request.getRequestURI(), request.getContextPath())
                .pathWithinApplication().elements()) {
            path.append(element instanceof PathContainer.PathSegment segment ? segment.valueToMatch() : element.value());
        }
        return path.toString();
    }

    private String clientAddress(HttpServletRequest request) {
        return addressResolver.resolve(request);
    }

    private void cleanupOccasionally(long now) {
        if (requestsSeen.incrementAndGet() % 1_000 != 0) {
            return;
        }
        long oldestUseful = now - longestWindow().multipliedBy(2).toMillis();
        windows.entrySet().removeIf(entry -> entry.getValue().lastSeen() < oldestUseful);
    }

    private Duration longestWindow() {
        Duration longest = Duration.ZERO;
        for (RateLimitProperties.Limit limit : new RateLimitProperties.Limit[]{
                properties.getLogin(),
                properties.getGoogle(),
                properties.getRegister(),
                properties.getAccountRecovery(),
                properties.getPublicTrackingRead(),
                properties.getPublicTrackingAction(),
                properties.getMercadoPagoWebhook()}) {
            if (limit.getWindow().compareTo(longest) > 0) {
                longest = limit.getWindow();
            }
        }
        return longest;
    }

    private record Policy(String name, RateLimitProperties.Limit limit) {
    }

    private record Decision(boolean allowed, int remaining, long retryAfterSeconds) {
    }

    private static final class SlidingWindow {
        private final ArrayDeque<Long> timestamps = new ArrayDeque<>();
        private long lastSeen;

        synchronized Decision acquire(long now, long windowMillis, int limit) {
            long cutoff = now - windowMillis;
            while (!timestamps.isEmpty() && timestamps.peekFirst() <= cutoff) {
                timestamps.removeFirst();
            }
            lastSeen = now;
            if (timestamps.size() >= limit) {
                long waitMillis = Math.max(1, timestamps.peekFirst() + windowMillis - now);
                long waitSeconds = Math.max(1, (waitMillis + 999) / 1_000);
                return new Decision(false, 0, waitSeconds);
            }
            timestamps.addLast(now);
            return new Decision(true, limit - timestamps.size(), 0);
        }

        synchronized long lastSeen() {
            return lastSeen;
        }
    }
}
