package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import java.util.Locale;

/** Tracking codes are upper-case; a customer may type or paste them in any case, with stray spaces. */
final class CodigoSeguimiento {
    private CodigoSeguimiento() { }

    static String normalizar(String codigo) {
        return codigo == null ? "" : codigo.trim().toUpperCase(Locale.ROOT);
    }
}
