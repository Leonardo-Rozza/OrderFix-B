package com.leonardorozza.mvgrreparacionesbackend.reportes;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoMovimientoStock;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoMovimientoStock.*;

/**
 * When to buy an article again and how many, from the speed at which it leaves the stock. An estimate, not money:
 * that is why it uses {@code double}.
 *
 * @param unidades  units that left in the window, minus the ones that came back
 * @param seAcaba   day the stock reaches zero at this speed; null without a speed
 * @param comprarEl last day to order without going under the minimum while the supplier delivers; never in the past
 * @param cantidad  units for {@link #DIAS_COBERTURA} days counted from the delivery, plus what the minimum lacks then
 */
public record Reposicion(Estado estado, int unidades, double porDia, LocalDate seAcaba, LocalDate comprarEl,
                         Integer cantidad, boolean pedirPorMinimo) {

    public enum Estado { CON_FECHA, FALTAN_DATOS, SIN_SALIDA }

    /** A recommendation, not an order: the workshop knows what the numbers do not. */
    public enum Prioridad { ALTA, MEDIA, BAJA }

    /** How far back the speed looks. */
    static final int DIAS_VENTANA = 60;
    /** With less history or fewer units than these, a date would be a guess. */
    static final int DIAS_MINIMOS = 14;
    static final int UNIDADES_MINIMAS = 3;
    /** One big sale is not a habit. */
    static final int DIAS_CON_SALIDAS_MINIMOS = 3;
    private static final int DIAS_PRIORIDAD_MEDIA = 7;
    /** How long the suggested purchase should last. */
    static final int DIAS_COBERTURA = 30;

    static final Set<TipoMovimientoStock> EN_REPARACIONES =
            Set.of(REPUESTO_AGREGADO, REPUESTO_MODIFICADO, REPUESTO_QUITADO, DEVUELTO_AL_CANCELAR);
    static final Set<TipoMovimientoStock> EN_VENTAS = Set.of(VENTA, VENTA_ANULADA);

    /**
     * Sales and repairs are measured apart because their history can start on different days: a workshop that began
     * selling at the counter last month did not sell zero before.
     *
     * @param movimientos       changes of this article since {@code desde}, oldest first
     * @param desde             start of its history inside the window
     * @param desdeVentas       the same for counter sales; null when the workshop never sold
     * @param demora            days the supplier takes
     */
    static Reposicion calcular(int stock, int minimo, List<MovimientoReporte> movimientos, LocalDateTime desde,
                               LocalDateTime desdeVentas, LocalDateTime ahora, LocalDate hoy, int demora) {
        int reparaciones = salidas(movimientos, EN_REPARACIONES);
        int ventas = salidas(movimientos, EN_VENTAS);
        int unidades = reparaciones + ventas;
        boolean enElMinimo = minimo > 0 && stock <= minimo;
        if (unidades == 0) {
            return new Reposicion(Estado.SIN_SALIDA, 0, 0, null, null, null, enElMinimo);
        }
        boolean pocaHistoria = reparaciones > 0 && dias(desde, ahora) < DIAS_MINIMOS
                || ventas > 0 && (desdeVentas == null || dias(desdeVentas, ahora) < DIAS_MINIMOS);
        if (pocaHistoria || unidades < UNIDADES_MINIMAS || diasConSalidas(movimientos) < DIAS_CON_SALIDAS_MINIMOS) {
            return new Reposicion(Estado.FALTAN_DATOS, unidades, 0, null, null, null, enElMinimo);
        }
        double porDia = ritmo(reparaciones, stock, movimientos, desde, ahora)
                + ritmo(ventas, stock, movimientos, desdeVentas, ahora);
        long hastaElMinimo = (long) Math.floor(Math.max(0, stock - minimo) / porDia);
        // Without stock nothing is sold while the supplier delivers, so those days ask for nothing.
        double alLlegar = Math.max(0, stock - porDia * demora);
        double faltante = Math.max(0, minimo - alLlegar);
        return new Reposicion(Estado.CON_FECHA, unidades, porDia,
                hoy.plusDays((long) Math.floor(stock / porDia)),
                hoy.plusDays(Math.max(0, hastaElMinimo - demora)),
                (int) Math.ceil(porDia * DIAS_COBERTURA + faltante - 1e-9), false);
    }

    Prioridad prioridad(LocalDate hoy) {
        if (comprarEl == null || !comprarEl.isAfter(hoy)) {
            return Prioridad.ALTA;
        }
        return comprarEl.isAfter(hoy.plusDays(DIAS_PRIORIDAD_MEDIA)) ? Prioridad.BAJA : Prioridad.MEDIA;
    }

    /** Days on which more units left than came back. */
    private static long diasConSalidas(List<MovimientoReporte> movimientos) {
        return movimientos.stream().filter(m -> EN_REPARACIONES.contains(m.tipo()) || EN_VENTAS.contains(m.tipo()))
                .collect(Collectors.groupingBy(m -> m.fecha().toLocalDate(), Collectors.summingInt(MovimientoReporte::delta)))
                .values().stream().filter(delta -> delta < 0).count();
    }

    private static int salidas(List<MovimientoReporte> movimientos, Set<TipoMovimientoStock> tipos) {
        return Math.max(0, -movimientos.stream().filter(m -> tipos.contains(m.tipo()))
                .mapToInt(MovimientoReporte::delta).sum());
    }

    private static double ritmo(int unidades, int stock, List<MovimientoReporte> movimientos,
                                LocalDateTime desde, LocalDateTime ahora) {
        return unidades == 0 ? 0 : unidades / Math.max(DIAS_MINIMOS, diasConStock(stock, movimientos, desde, ahora));
    }

    /** A product that ran out did not stop being wanted: only the days it could be sold count. */
    static double diasConStock(int stock, List<MovimientoReporte> movimientos, LocalDateTime desde,
                                       LocalDateTime ahora) {
        Duration conStock = Duration.ZERO; // added up whole: rounding each stretch moved the date by a day
        LocalDateTime marca = desde;
        int habia = movimientos.isEmpty() ? stock
                : movimientos.getFirst().stockResultante() - movimientos.getFirst().delta();
        for (MovimientoReporte m : movimientos) {
            if (m.fecha().isAfter(marca)) {
                conStock = habia > 0 ? conStock.plus(Duration.between(marca, m.fecha())) : conStock;
                marca = m.fecha();
            }
            habia = m.stockResultante();
        }
        return dias(habia > 0 ? conStock.plus(Duration.between(marca, ahora)) : conStock);
    }

    static double dias(LocalDateTime desde, LocalDateTime hasta) {
        return dias(Duration.between(desde, hasta));
    }

    private static double dias(Duration tiempo) {
        return tiempo.toMinutes() / (24d * 60);
    }
}
