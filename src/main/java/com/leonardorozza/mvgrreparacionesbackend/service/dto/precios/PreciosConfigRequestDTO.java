package com.leonardorozza.mvgrreparacionesbackend.service.dto.precios;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;

import java.math.BigDecimal;

/** Replaces both settings: a null clears its value. */
public record PreciosConfigRequestDTO(
        @DecimalMin(value = "1", message = "El dólar propio tiene que estar entre 1 y 9999,99.")
        @DecimalMax(value = "9999.99", message = "El dólar propio tiene que estar entre 1 y 9999,99.")
        @Digits(integer = 4, fraction = 2, message = "El dólar propio admite hasta 2 decimales.")
        BigDecimal dolarPropio,

        @DecimalMin(value = "0", message = "El recargo tiene que estar entre 0 y 1000.")
        @DecimalMax(value = "1000", message = "El recargo tiene que estar entre 0 y 1000.")
        @Digits(integer = 4, fraction = 2, message = "El recargo admite hasta 2 decimales.")
        BigDecimal recargo
) {
}
