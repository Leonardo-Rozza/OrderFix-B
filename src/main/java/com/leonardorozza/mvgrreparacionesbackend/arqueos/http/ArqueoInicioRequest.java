package com.leonardorozza.mvgrreparacionesbackend.arqueos.http;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.UUID;

/** @param operacionId identity of the form; send the same one when retrying */
public record ArqueoInicioRequest(
        @NotNull UUID operacionId,
        @NotNull @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal contado
) {
}
