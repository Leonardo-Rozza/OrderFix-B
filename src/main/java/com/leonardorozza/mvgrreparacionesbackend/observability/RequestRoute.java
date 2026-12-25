package com.leonardorozza.mvgrreparacionesbackend.observability;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.servlet.HandlerMapping;

/** Names the place of the API that was asked. The address itself can carry a tracking code, so it is never logged. */
public final class RequestRoute {

    private static final int KNOWN_SEGMENTS = 2;

    private RequestRoute() { }

    public static String of(HttpServletRequest request) {
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (pattern != null && !"/**".equals(pattern.toString())) return pattern.toString();
        // No controller took it: a filter answered first, or the address does not exist.
        String path = request.getRequestURI();
        if (path == null) return "/*";
        var route = new StringBuilder();
        int segments = 0;
        for (String segment : path.split("/")) {
            if (segment.isEmpty()) continue;
            if (++segments > KNOWN_SEGMENTS) { route.append("/*"); break; }
            route.append('/').append(segment.matches("[a-z][a-z-]{0,30}") ? segment : "*");
        }
        return route.isEmpty() ? "/" : route.toString();
    }
}
