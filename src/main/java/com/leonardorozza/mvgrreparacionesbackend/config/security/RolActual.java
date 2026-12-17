package com.leonardorozza.mvgrreparacionesbackend.config.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** Role of the caller for services that shape their answer by role (the HTTP gate stays on the controller). */
public final class RolActual {

    private RolActual() {
    }

    public static boolean esAdmin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null
                && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
    }
}
