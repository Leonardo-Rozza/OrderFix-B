package com.leonardorozza.mvgrreparacionesbackend.importacion;

import java.math.BigDecimal;
import java.util.List;

/** What storing the file would do, row by row. */
public record RevisionResponse(List<Fila> filas) {

    public enum Estado {
        /** It will be created. */
        NUEVO,
        /** It exists and its cost or its price will change. */
        CAMBIA,
        /** It exists and nothing changes. */
        IGUAL,
        /** It is left out; {@code motivo} says why. */
        PROBLEMA
    }

    /**
     * @param fila           Excel number of the row
     * @param costo          in pesos, or null when the cost is in dollars or not known
     * @param costoAntes     the stored one, only when it changes
     * @param precio         sale price it will have, null when there is none to give it
     * @param precioAntes    the stored one, only when it changes
     * @param precioSugerido the price is the suggested one, not one from the file
     * @param stock          only for new articles: the stock of an existing one is never touched
     */
    public record Fila(int fila, Estado estado, String nombre, BigDecimal costo, BigDecimal costoUsd,
                       BigDecimal costoAntes, BigDecimal costoUsdAntes, BigDecimal precio, BigDecimal precioAntes,
                       boolean precioSugerido, Integer stock, String motivo) {
    }

    /** @param omitidos rows that would have been stored and the person left out */
    public record Resultado(int nuevos, int cambiados, int iguales, int problemas, int omitidos) {
    }
}
