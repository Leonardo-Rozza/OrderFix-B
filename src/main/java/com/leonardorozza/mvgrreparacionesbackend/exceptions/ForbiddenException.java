package com.leonardorozza.mvgrreparacionesbackend.exceptions;

/**
 * La acción está prohibida por una regla de negocio (HTTP 403), con un código estable y un mensaje
 * pensado para el usuario. Para los rechazos por rol del framework sigue valiendo
 * {@code AccessDeniedException}.
 */
public class ForbiddenException extends RuntimeException {

    private final String code;

    public ForbiddenException(String code, String message) {
        super(message);
        this.code = code == null || code.isBlank() ? null : code.trim();
    }

    public String getCode() {
        return code;
    }
}
