package com.leonardorozza.mvgrreparacionesbackend.service.finanzas;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Repuesto;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

/**
 * Profit of one repair: what is charged minus what its parts cost the workshop. ADMIN only.
 *
 * <p>Parts whose stock went back on cancellation do not count. With any counted part without a cost the profit is
 * {@code null} (missing is not zero) and those parts are listed so the admin can confirm them.
 */
public record GananciaOrden(
        BigDecimal total,
        BigDecimal costoRepuestos,
        BigDecimal ganancia,
        List<RepuestoSinCosto> repuestosSinCosto) {

    /** A counted part with no cost yet; {@code costoSugerido} is the linked article's current cost, if any. */
    public record RepuestoSinCosto(Long id, String nombre, int cantidad, BigDecimal costoSugerido) { }

    /**
     * @param total          what the repair charges today ({@code Reparacion.calcularTotal()})
     * @param costoSugerido  lookup of the suggestion, asked only for counted parts without cost
     */
    public static GananciaOrden calcular(
            BigDecimal total, Collection<Repuesto> repuestos, Function<Repuesto, BigDecimal> costoSugerido) {
        BigDecimal costo = BigDecimal.ZERO;
        List<Repuesto> sinCosto = new java.util.ArrayList<>();
        for (Repuesto repuesto : repuestos) {
            if (repuesto.isStockDevuelto()) {
                continue;
            }
            if (repuesto.getCosto() == null) {
                sinCosto.add(repuesto);
            } else {
                costo = costo.add(repuesto.getCosto().multiply(BigDecimal.valueOf(cantidad(repuesto))));
            }
        }
        List<RepuestoSinCosto> faltantes = sinCosto.stream()
                .sorted(Comparator.comparing(Repuesto::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(r -> new RepuestoSinCosto(r.getId(), r.getNombre(), cantidad(r), costoSugerido.apply(r)))
                .toList();
        return new GananciaOrden(total, costo, faltantes.isEmpty() ? total.subtract(costo) : null, faltantes);
    }

    /** Same floor as {@code Reparacion.calcularTotalRepuestos}: legacy rows may carry a quantity below 1. */
    private static int cantidad(Repuesto repuesto) {
        return Math.max(1, repuesto.getCantidad());
    }
}
