package com.leonardorozza.mvgrreparacionesbackend.persistence.entity;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * PostgreSQL and H2 store timestamps with microsecond precision. A charge must expose the same
 * annulment instant before and after a database round-trip, whatever the JVM clock resolution.
 */
class CobroTimestampPrecisionTest {

    @Test
    void annulmentInstantIsTruncatedToTheStoredMicrosecondPrecision() {
        Cobro cobro = Cobro.builder().build();

        cobro.anular(LocalDateTime.of(2026, 12, 8, 17, 15, 49, 763_353_126), new User(), "Carga incorrecta");

        assertThat(cobro.getAnuladoAt()).isEqualTo(LocalDateTime.of(2026, 12, 8, 17, 15, 49, 763_353_000));
    }
}
