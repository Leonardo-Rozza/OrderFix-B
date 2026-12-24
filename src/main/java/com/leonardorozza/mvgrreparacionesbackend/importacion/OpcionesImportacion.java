package com.leonardorozza.mvgrreparacionesbackend.importacion;

import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * What the person confirmed about the file. Columns are indexes from 0; one that is null is not in the file.
 *
 * @param sumarAlNombre columns that complete the name, in order: "Módulo" + "Samsung" + "A14"
 * @param moneda        currency of the cost column; sale prices are always in pesos
 * @param cambiarPrecio the one answer for every article that already exists
 * @param omitir        Excel numbers of the rows left out by the person, only used when storing
 */
public record OpcionesImportacion(
        @NotNull @PositiveOrZero Integer hoja,
        @NotNull(message = "Decinos en qué columna está el artículo.") @PositiveOrZero @Max(PlanillaExcel.MAX_COLUMNAS - 1) Integer nombre,
        @Size(max = 3) List<@NotNull @PositiveOrZero @Max(PlanillaExcel.MAX_COLUMNAS - 1) Integer> sumarAlNombre,
        @PositiveOrZero @Max(PlanillaExcel.MAX_COLUMNAS - 1) Integer costo,
        @PositiveOrZero @Max(PlanillaExcel.MAX_COLUMNAS - 1) Integer stock,
        @PositiveOrZero @Max(PlanillaExcel.MAX_COLUMNAS - 1) Integer precio,
        @PositiveOrZero @Max(PlanillaExcel.MAX_COLUMNAS - 1) Integer codigo,
        @PositiveOrZero @Max(PlanillaExcel.MAX_COLUMNAS - 1) Integer categoria,
        @NotNull Moneda moneda,
        boolean cambiarPrecio,
        @Size(max = PlanillaExcel.MAX_FILAS) List<@NotNull Integer> omitir) {

    public enum Moneda { ARS, USD }

    void exigirColumnasDistintas() {
        List<Integer> usadas = Stream.concat(Stream.of(nombre, costo, stock, precio, codigo, categoria).filter(Objects::nonNull),
                columnasDelNombre().stream()).toList();
        if (new HashSet<>(usadas).size() != usadas.size()) {
            throw new BadRequestException("EXCEL_COLUMNAS", "Elegiste la misma columna para dos datos distintos.");
        }
    }

    List<Integer> columnasDelNombre() {
        return sumarAlNombre == null ? List.of() : sumarAlNombre;
    }

    Set<Integer> omitidas() {
        return omitir == null ? Set.of() : Set.copyOf(omitir);
    }
}
