package com.leonardorozza.mvgrreparacionesbackend.reportes;

import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PeriodoReporteTest {

    private static final LocalDate HOY = LocalDate.of(2026, 12, 24);

    @ParameterizedTest(name = "{0} to {1} is compared with {2} to {3}")
    @CsvSource({
            "2026-12-01, 2026-12-24, 2026-11-01, 2026-11-24", // the month so far
            "2026-11-01, 2026-11-30, 2026-10-01, 2026-10-31", // a whole month, one day longer before
            "2026-03-01, 2026-03-31, 2026-02-01, 2026-02-28",
            "2026-03-01, 2026-03-30, 2026-02-01, 2026-02-28", // that day does not exist in February
            "2026-12-10, 2026-12-16, 2026-12-03, 2026-12-09", // a week against the week before
            "2026-12-24, 2026-12-24, 2026-12-23, 2026-12-23",
            "2026-11-01, 2026-12-24, 2026-09-08, 2026-10-31"  // several months: the same number of days before
    })
    void thePreviousPeriod(LocalDate desde, LocalDate hasta, LocalDate antesDesde, LocalDate antesHasta) {
        PeriodoReporte anterior = PeriodoReporte.de(desde, hasta, HOY).anterior();
        assertThat(anterior.desde()).isEqualTo(antesDesde);
        assertThat(anterior.hasta()).isEqualTo(antesHasta);
    }

    @ParameterizedTest
    @CsvSource({
            "2026-12-02, 2026-12-01, RANGO_INVALIDO",
            "2026-12-02, 2026-12-25, RANGO_FUTURO",
            "2025-12-23, 2026-12-24, RANGO_MUY_LARGO"
    })
    void aPeriodThatMakesNoSenseIsRefused(LocalDate desde, LocalDate hasta, String codigo) {
        assertThatThrownBy(() -> PeriodoReporte.de(desde, hasta, HOY))
                .isInstanceOfSatisfying(BadRequestException.class, e -> assertThat(e.getCode()).isEqualTo(codigo));
    }

    @Test
    void aWholeYearFits() {
        assertThat(PeriodoReporte.de(LocalDate.of(2025, 12, 24), HOY, HOY).dias()).isEqualTo(366);
    }
}
