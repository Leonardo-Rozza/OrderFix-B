package com.leonardorozza.mvgrreparacionesbackend.reportes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * What was sold at the counter in a period, and what repairs used.
 *
 * @param usoEnReparacionesDesde first day with a record of what repairs used
 * @param dias                   only the days with sales
 * @param productos              the ones sold or used, the most sold first
 */
public record ReporteProductosResponse(LocalDate desde, LocalDate hasta, Totales totales, Anterior anterior,
                                       LocalDate usoEnReparacionesDesde, List<Dia> dias, List<Producto> productos) {

    /**
     * @param ganancia         of the units with a known cost; null when none has one
     * @param unidadesSinCosto units left out of {@code ganancia}
     */
    public record Totales(long ventas, long unidades, BigDecimal vendido, BigDecimal ganancia, long unidadesSinCosto) {
    }

    public record Anterior(LocalDate desde, LocalDate hasta, Totales totales) {
    }

    public record Dia(LocalDate fecha, long unidades, BigDecimal vendido) {
    }

    /**
     * @param articuloId     null for a loose item, grouped by name
     * @param stock          today's; null for a loose item
     * @param enReparaciones units used in repairs, never added to what was sold
     */
    public record Producto(Long articuloId, String nombre, String categoria, Integer stock, long unidades,
                           BigDecimal vendido, BigDecimal ganancia, long unidadesSinCosto, long enReparaciones) {
    }
}
