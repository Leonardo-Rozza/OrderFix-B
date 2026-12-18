package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Same case table as the frontend's telefono.test.ts: keep both in sync. */
class TelefonoWhatsappTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "11 4555-0199|5491145550199",
            "011 4555-0199|5491145550199",
            "011 15 4555-0199|5491145550199",
            "11 15 4555-0199|5491145550199",
            "351 15 555-1234|5493515551234",
            "0351 155551234|5493515551234",
            "2954 15 123456|5492954123456",
            "+54 9 11 4555-0199|5491145550199",
            "+1 415 555 0100|14155550100",
            "0054 9 11 4555 0199|5491145550199",
            "54 9 11 4555 0199|5491145550199",
    })
    void completesTheNumber(String input, String expected) {
        assertThat(TelefonoWhatsapp.normalizar(input)).contains(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"4555-0199", "   ", "abc"})
    void reportsNotCompletable(String input) {
        assertThat(TelefonoWhatsapp.normalizar(input)).isEqualTo(Optional.empty());
    }

    @Test
    void twelveDigitsWithoutMobile15AreNotCompletable() {
        assertThat(TelefonoWhatsapp.normalizar("1145550199 12")).isEmpty();
    }
}
