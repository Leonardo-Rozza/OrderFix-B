package com.leonardorozza.mvgrreparacionesbackend.reportes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * What to buy again and what does not move. It looks back from today, whatever the period of the screen.
 *
 * @param dias            days of history it could look at, up to 60
 * @param comprar         the ones to order in the next 30 days, the most urgent first
 * @param masAdelante     how many have a later date
 * @param faltanDatos     how many had movement but not enough for a date
 * @param costoTotal      of the suggested units with a known cost; null when none has one
 * @param sinCosto        how many of {@code comprar} are left out of {@code costoTotal}
 * @param quietosDesde    first day the products without movement can be told; null when they already are
 * @param quietos         in stock and without any movement out, the most expensive first, up to 100
 * @param quietosCantidad all of them
 * @param quietosCosto    the known costs added up; null when none has a cost
 * @param quietosSinCosto how many of them are left out of {@code quietosCosto}
 */
public record ReposicionResponse(int dias, int demora, int cobertura, List<Compra> comprar, int masAdelante,
                                 int faltanDatos, BigDecimal costoTotal, int sinCosto, LocalDate quietosDesde,
                                 List<Quieto> quietos, int quietosCantidad, BigDecimal quietosCosto,
                                 int quietosSinCosto) {

    public enum Motivo { RITMO, MINIMO }

    /** With {@code MINIMO} there is no speed yet: it is listed because the stock reached its minimum. */
    public record Compra(Long articuloId, String nombre, String categoria, int stock, int stockMinimo, Motivo motivo,
                         int unidades, BigDecimal porMes, LocalDate seAcaba, LocalDate comprarEl,
                         Reposicion.Prioridad prioridad, Integer cantidad, BigDecimal costo) {
    }

    public record Quieto(Long articuloId, String nombre, String categoria, int stock, BigDecimal costo) {
    }
}
