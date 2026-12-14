package com.leonardorozza.mvgrreparacionesbackend.shared;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextoBusquedaTest {

    @Test
    void stripsSpanishAccentsAndLowercases() {
        assertThat(TextoBusqueda.normalizar("PÉREZ")).isEqualTo("perez");
        assertThat(TextoBusqueda.normalizar("Sofía")).isEqualTo("sofia");
        assertThat(TextoBusqueda.normalizar("áéíóúü ÁÉÍÓÚÜ")).isEqualTo("aeiouu aeiouu");
    }

    @Test
    void mapsEnyeToPlainN() {
        assertThat(TextoBusqueda.normalizar("Núñez")).isEqualTo("nunez");
        assertThat(TextoBusqueda.normalizar("PEÑA")).isEqualTo("pena");
    }

    @Test
    void trimsInput() {
        assertThat(TextoBusqueda.normalizar("  Pérez ")).isEqualTo("perez");
    }

    @Test
    void blankOrNullHasNoPattern() {
        assertThat(TextoBusqueda.patron(null)).isNull();
        assertThat(TextoBusqueda.patron("")).isNull();
        assertThat(TextoBusqueda.patron("   ")).isNull();
    }

    @Test
    void patternWrapsNormalizedTextInWildcards() {
        assertThat(TextoBusqueda.patron("Sofía")).isEqualTo("%sofia%");
    }

    @Test
    void likeWildcardsAndEscapeCharAreEscaped() {
        assertThat(TextoBusqueda.patron("50%")).isEqualTo("%50!%%");
        assertThat(TextoBusqueda.patron("a_b")).isEqualTo("%a!_b%");
        assertThat(TextoBusqueda.patron("hola!")).isEqualTo("%hola!!%");
    }
}
