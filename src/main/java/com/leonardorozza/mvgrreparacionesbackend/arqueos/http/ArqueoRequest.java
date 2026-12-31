package com.leonardorozza.mvgrreparacionesbackend.arqueos.http;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * @param operacionId identity of the form; send the same one when retrying
 * @param dejado      what stays in the drawer; everything that was counted when it is not sent
 * @param esperado    the expected amount that was on the screen; if it is no longer that one, nothing is saved
 */
public record ArqueoRequest(
        @NotNull UUID operacionId,
        @NotNull @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal contado,
        @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal dejado,
        @Size(max = 200) @Texto(renglones = true) String nota,
        BigDecimal esperado
) {
    public ArqueoRequest {
        nota = nota == null || nota.isBlank() ? null : nota.strip();
    }

    public BigDecimal loQueQueda() {
        return dejado == null ? contado : dejado;
    }
}
