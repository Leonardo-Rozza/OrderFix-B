package com.leonardorozza.mvgrreparacionesbackend.importacion;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Numbers typed as text, the way people write them in Argentina. */
class NumeroEscritoTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "1500|1500", "1.500|1500", "1.500,50|1500.50", "1500,5|1500.5", "1500.50|1500.50", "$ 1.500|1500",
            "1,500.50|1500.50", "1.234.567|1234567", "1,234,567|1234567", "US$ 12,5|12.5", "u$s 12|12", "ARS 900|900",
            "12.5|12.5", "0,75|0.75", "0.750|0.750", "-3|-3", "$1.500.-|1500"})
    void readsWhatPeopleWrite(String escrito, BigDecimal esperado) {
        assertThat(NumeroEscrito.leer(escrito)).isEqualByComparingTo(esperado);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "-", "$"})
    void blankOrADashIsNoNumber(String escrito) {
        assertThat(NumeroEscrito.leer(escrito)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"consultar", "1,500", "10 u", "#N/A", "1.50.0", "1,5,0", "12/5", "1500 + IVA"})
    void whatIsNotOneNumberIsNotGuessed(String escrito) {
        assertThatThrownBy(() -> NumeroEscrito.leer(escrito)).isInstanceOf(NumberFormatException.class);
    }

    @Test
    void aNumericCellIsTakenAsItIs() {
        assertThat(NumeroEscrito.leer(new BigDecimal("1.500"))).isEqualByComparingTo("1.5");
        assertThat(NumeroEscrito.leer((Object) null)).isNull();
    }
}
