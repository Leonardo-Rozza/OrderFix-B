package com.leonardorozza.mvgrreparacionesbackend.service.inflacion;

/** The source did not give a usable answer. Never carries the response body. */
public class InflacionUnavailableException extends RuntimeException {

    public InflacionUnavailableException(String message) {
        super(message);
    }
}
