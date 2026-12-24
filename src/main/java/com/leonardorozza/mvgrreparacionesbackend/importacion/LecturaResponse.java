package com.leonardorozza.mvgrreparacionesbackend.importacion;

import java.util.List;

/**
 * What the file has and what each column seems to be. Nothing was stored.
 *
 * @param filas rows with data, without the titles
 */
public record LecturaResponse(List<String> hojas, int hoja, int filas, List<Columna> columnas, Propuesta propuesta) {

    /** @param titulo null when the file has no titles or this column has none */
    public record Columna(int indice, String titulo, List<String> ejemplos) {
    }

    /** @param sumarAlNombre brand and model when they are in columns of their own */
    public record Propuesta(Integer nombre, List<Integer> sumarAlNombre, Integer costo, Integer stock, Integer precio, Integer codigo,
                            Integer categoria, OpcionesImportacion.Moneda moneda) {
    }
}
