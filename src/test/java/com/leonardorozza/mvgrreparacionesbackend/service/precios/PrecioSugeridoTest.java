package com.leonardorozza.mvgrreparacionesbackend.service.precios;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class PrecioSugeridoTest {

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    @Test
    void roundsTheCostPlusMarkupUpToTheNextHundred() {
        assertThat(PrecioSugerido.calcular(d("33000"), d("40"))).isEqualByComparingTo("46200");
        assertThat(PrecioSugerido.calcular(d("32983.60"), d("40"))).isEqualByComparingTo("46200");
    }

    @Test
    void anExactHundredStaysAndAnythingAboveGoesToTheNext() {
        assertThat(PrecioSugerido.calcular(d("100"), d("0"))).isEqualByComparingTo("100");
        assertThat(PrecioSugerido.calcular(d("100.01"), d("0"))).isEqualByComparingTo("200");
        assertThat(PrecioSugerido.calcular(d("0.01"), d("0"))).isEqualByComparingTo("100");
    }

    @Test
    void thereIsNoSuggestionWithoutACostOrAMarkup() {
        assertThat(PrecioSugerido.calcular(null, d("40"))).isNull();
        assertThat(PrecioSugerido.calcular(d("0"), d("40"))).isNull();
        assertThat(PrecioSugerido.calcular(d("0.00"), d("0"))).isNull();
        assertThat(PrecioSugerido.calcular(d("1000"), null)).isNull();
    }

    @Test
    void aSuggestionThatDoesNotFitTheMoneyColumnIsDroppedNotCapped() {
        // 99999999.99 x 2 does not fit NUMERIC(10,2): a wrong price would be worse than none.
        assertThat(PrecioSugerido.calcular(d("99999999.99"), d("100"))).isNull();
        assertThat(PrecioSugerido.calcular(d("99999900"), d("0"))).isEqualByComparingTo("99999900");
        assertThat(PrecioSugerido.calcular(d("99999999.99"), d("0"))).isNull(); // rounds up to 100000000
    }

    @Test
    void aPriceBehindIsUnderNinetyFivePercentOfTheSuggestion() {
        BigDecimal suggested = d("46200");
        assertThat(PrecioSugerido.atrasado(d("43889.99"), suggested)).isTrue();
        assertThat(PrecioSugerido.atrasado(d("43890"), suggested)).isFalse(); // exactly 95 %
        assertThat(PrecioSugerido.atrasado(d("46200"), suggested)).isFalse();
        assertThat(PrecioSugerido.atrasado(d("0"), suggested)).isTrue();
    }

    @Test
    void withoutASuggestionNothingIsBehind() {
        assertThat(PrecioSugerido.atrasado(d("0"), null)).isFalse();
        assertThat(PrecioSugerido.atrasado(null, d("100"))).isFalse();
    }
}
