package com.leonardorozza.mvgrreparacionesbackend.shared;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Same case table as {@code texto.test.ts} in the web: keep both in sync. */
class TextosTest {

    @ParameterizedTest
    @ValueSource(strings = {"Ana 🔧", "❤️", "Ana 🇦🇷", "1️⃣", "👍🏽", "👨‍👩‍👧", "✓ listo", "★★★", "⌚", "◽", "\uF8FF", "a\uD83D"})
    void picturesAreNotText(String valor) {
        assertThat(Textos.tieneEmojis(valor)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Ñandú & Cía. «El 1º»", "Pantalla 6,1\" #2 (50 %) + módulo", "Motorola® Moto™ ©", "90 °C, 5 Ω, 10 µF",
            "$ 1.500 / US$ 2 / € 3", "¿Anda? ¡No!", "a → b", "• uno", "l'écran – “ok”…", "José Müller", "1-4-7*#", ""})
    void whatPeopleWriteIsText(String valor) {
        assertThat(Textos.tieneEmojis(valor)).isFalse();
    }

    @Test
    void oneLineKeepsNoLongBlanksNorInvisibleCharacters() {
        assertThat(Textos.enUnRenglon("  Ana \u0000 \t\n  Pérez\u200B\uFEFF  ")).isEqualTo("Ana Pérez");
        assertThat(Textos.enUnRenglon("Ana\u00A0\u2003\u3000Pérez")).isEqualTo("Ana Pérez");
        assertThat(Textos.enUnRenglon("\u200B \u200B")).isEmpty();
        assertThat(Textos.enUnRenglon(null)).isNull();
    }

    @Test
    void severalLinesKeepTheirBreaksWithAtMostOneEmptyLine() {
        assertThat(Textos.enRenglones(" Pantalla   rota \r\n\r\n\n\n  Sin   señal\u0007\u2028fin \n\n"))
                .isEqualTo("Pantalla rota\n\nSin señal\nfin");
        assertThat(Textos.enRenglones(null)).isNull();
    }

    @Test
    void anImportedNameLosesItsPictures() {
        assertThat(Textos.sinEmojis("🔥 Funda ❤️ A10 👍🏽")).isEqualTo("Funda A10");
        assertThat(Textos.sinEmojis("🔥")).isNull();
        assertThat(Textos.sinEmojis(null)).isNull();
    }
}
