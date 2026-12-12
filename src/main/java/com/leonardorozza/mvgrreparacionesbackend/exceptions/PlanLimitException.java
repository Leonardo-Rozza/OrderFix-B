package com.leonardorozza.mvgrreparacionesbackend.exceptions;

/**
 * Se lanza cuando una acción supera los límites del plan actual del taller
 * (ej: tope de reparaciones del plan FREE) o la suscripción no está vigente.
 */
public class PlanLimitException extends RuntimeException {

    private final String code;

    public PlanLimitException(String message) {
        this(null, message);
    }

    public PlanLimitException(String code, String message) {
        super(message);
        this.code = code == null || code.isBlank() ? null : code.trim();
    }

    public String getCode() {
        return code;
    }
}
