package com.leonardorozza.mvgrreparacionesbackend.config.filter;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.RequestPath;

/** The path as Spring MVC matches it. Comparing the raw URI would let "/api/auth/%6Cogin" reach the login unnoticed. */
final class RoutedPath {
    private RoutedPath() { }

    static String of(HttpServletRequest request) {
        var path = new StringBuilder();
        for (PathContainer.Element element : RequestPath.parse(request.getRequestURI(), request.getContextPath())
                .pathWithinApplication().elements()) {
            path.append(element instanceof PathContainer.PathSegment segment ? segment.valueToMatch() : element.value());
        }
        return path.toString();
    }
}
