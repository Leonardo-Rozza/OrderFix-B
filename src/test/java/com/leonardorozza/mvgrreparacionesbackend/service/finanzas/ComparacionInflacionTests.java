package com.leonardorozza.mvgrreparacionesbackend.service.finanzas;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class ComparacionInflacionTests {

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    @Test
    void contractExampleAdjustsThePreviousMonthAndGivesTheRealChange() {
        var total = ComparacionInflacion.comparar(bd("900000"), bd("800000"), bd("1.5"));
        var ganancia = ComparacionInflacion.comparar(bd("590000"), bd("500000"), bd("1.5"));

        assertThat(total.anteriorAjustado()).isEqualByComparingTo("812000.00");
        assertThat(total.variacionReal()).isEqualByComparingTo("10.8");
        assertThat(ganancia.anteriorAjustado()).isEqualByComparingTo("507500.00");
        assertThat(ganancia.variacionReal()).isEqualByComparingTo("16.3");
    }

    @Test
    void adjustedFigureRoundsHalfUpToTwoDecimals() {
        // 100.10 * 1.005 = 100.6005 ; 100.05 * 1.005 = 100.55025 ; 0.25 * 1.02 = 0.255 (tie)
        assertThat(ComparacionInflacion.comparar(bd("1"), bd("100.10"), bd("0.5")).anteriorAjustado())
                .isEqualByComparingTo("100.60");
        assertThat(ComparacionInflacion.comparar(bd("1"), bd("0.25"), bd("2")).anteriorAjustado())
                .isEqualByComparingTo("0.26");
    }

    @Test
    void realChangeIsComputedFromTheUnroundedAdjustedFigure() {
        // adjusted = 0.255 exactly; rounded to 0.26 the change of 0.30 would be 15.4, unrounded it is 17.6
        var cifra = ComparacionInflacion.comparar(bd("0.30"), bd("0.25"), bd("2"));

        assertThat(cifra.variacionReal()).isEqualByComparingTo("17.6");
    }

    @Test
    void aDropBelowTheAdjustedFigureIsNegative() {
        var cifra = ComparacionInflacion.comparar(bd("900"), bd("1000"), bd("0"));

        assertThat(cifra.variacionReal()).isEqualByComparingTo("-10.0");
    }

    @Test
    void aNonPositivePreviousFigureHasNoRealChange() {
        assertThat(ComparacionInflacion.comparar(bd("100"), bd("0"), bd("2")).variacionReal()).isNull();
        var loss = ComparacionInflacion.comparar(bd("100"), bd("-50"), bd("2"));
        assertThat(loss.variacionReal()).isNull();
        assertThat(loss.anteriorAjustado()).isEqualByComparingTo("-51.00");
    }
}
