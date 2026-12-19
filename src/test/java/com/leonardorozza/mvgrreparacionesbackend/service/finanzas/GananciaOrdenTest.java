package com.leonardorozza.mvgrreparacionesbackend.service.finanzas;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Repuesto;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GananciaOrdenTest {

    private static Repuesto part(long id, int cantidad, String costo) {
        return Repuesto.builder().id(id).nombre("P" + id).precio(BigDecimal.TEN).cantidad(cantidad)
                .costo(costo == null ? null : new BigDecimal(costo)).build();
    }

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    @Test
    void profitIsTotalMinusTheKnownCostTimesQuantity() {
        GananciaOrden g = GananciaOrden.calcular(bd("1000.00"),
                List.of(part(1, 2, "100.50"), part(2, 1, "50.00")), r -> null);

        assertThat(g.costoRepuestos()).isEqualByComparingTo("251.00");
        assertThat(g.ganancia()).isEqualByComparingTo("749.00");
        assertThat(g.total()).isEqualByComparingTo("1000.00");
        assertThat(g.repuestosSinCosto()).isEmpty();
    }

    @Test
    void zeroIsAValidCostAndNoPartsMeansTheWholeTotalIsProfit() {
        assertThat(GananciaOrden.calcular(bd("500"), List.of(part(1, 3, "0")), r -> null).ganancia())
                .isEqualByComparingTo("500");
        assertThat(GananciaOrden.calcular(bd("500"), List.of(), r -> null).ganancia())
                .isEqualByComparingTo("500");
    }

    @Test
    void aMissingCostMakesTheProfitNullAndListsThePartWithItsSuggestionOrderedById() {
        Repuesto b = part(9, 2, null);
        Repuesto a = part(3, 1, null);
        GananciaOrden g = GananciaOrden.calcular(bd("1000"),
                List.of(b, part(5, 1, "10"), a), r -> r.getId() == 3L ? bd("77.00") : null);

        assertThat(g.ganancia()).isNull();
        assertThat(g.costoRepuestos()).isEqualByComparingTo("10");
        assertThat(g.repuestosSinCosto()).extracting(GananciaOrden.RepuestoSinCosto::id).containsExactly(3L, 9L);
        assertThat(g.repuestosSinCosto().get(0).costoSugerido()).isEqualByComparingTo("77.00");
        assertThat(g.repuestosSinCosto().get(1).costoSugerido()).isNull();
        assertThat(g.repuestosSinCosto().get(1).cantidad()).isEqualTo(2);
        assertThat(g.repuestosSinCosto().get(1).nombre()).isEqualTo("P9");
    }

    @Test
    void returnedPartsAreLeftOut() {
        Repuesto returned = part(1, 2, "999");
        returned.setStockDevuelto(true);
        Repuesto returnedNoCost = part(2, 1, null);
        returnedNoCost.setStockDevuelto(true);

        GananciaOrden g = GananciaOrden.calcular(bd("100"), List.of(returned, returnedNoCost, part(3, 1, "40")),
                r -> null);

        assertThat(g.costoRepuestos()).isEqualByComparingTo("40");
        assertThat(g.ganancia()).isEqualByComparingTo("60");
        assertThat(g.repuestosSinCosto()).isEmpty();
    }

    @Test
    void legacyQuantityBelowOneCountsAsOneAndAWarrantyRepairCanLoseMoney() {
        GananciaOrden g = GananciaOrden.calcular(BigDecimal.ZERO, List.of(part(1, 0, "300")), r -> null);

        assertThat(g.costoRepuestos()).isEqualByComparingTo("300");
        assertThat(g.ganancia()).isEqualByComparingTo("-300");
    }

    @Test
    void theSuggestionLookupIsOnlyAskedForCountedPartsWithoutCost() {
        Map<Long, Integer> asked = new java.util.HashMap<>();
        GananciaOrden.calcular(bd("1"), List.of(part(1, 1, "5"), part(2, 1, null)), r -> {
            asked.merge(r.getId(), 1, Integer::sum);
            return null;
        });
        assertThat(asked).containsOnlyKeys(2L);
    }
}
