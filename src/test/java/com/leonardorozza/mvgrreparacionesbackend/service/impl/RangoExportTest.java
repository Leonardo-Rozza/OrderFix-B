package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class RangoExportTest {
    private static BusinessCalendar calendario(String instante) {
        return new BusinessCalendar(Clock.fixed(Instant.parse(instante), ZoneOffset.UTC),
                "America/Argentina/Buenos_Aires", ZoneOffset.UTC);
    }

    @Test
    void currentMonthSpansTheBusinessMonthAndNamesTheFile() {
        var rango = RangoExport.de(PeriodoExport.MES_ACTUAL, calendario("2026-12-18T17:35:00Z"));

        assertThat(rango.acotado()).isTrue();
        assertThat(rango.desde()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(rango.hasta()).isEqualTo(LocalDate.of(2027, 1, 1));
        assertThat(rango.desdeHora()).isEqualTo(LocalDateTime.of(2026, 12, 1, 3, 0));
        assertThat(rango.hastaHora()).isEqualTo(LocalDateTime.of(2027, 1, 1, 3, 0));
        assertThat(rango.etiqueta()).isEqualTo("diciembre 2026");
        assertThat(rango.nombreArchivo()).isEqualTo("ordenfix-export-2026-12.xlsx");
    }

    @Test
    void previousMonthCrossesTheYearInJanuary() {
        var rango = RangoExport.de(PeriodoExport.MES_ANTERIOR, calendario("2027-01-10T12:00:00Z"));

        assertThat(rango.desde()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(rango.hasta()).isEqualTo(LocalDate.of(2027, 1, 1));
        assertThat(rango.etiqueta()).isEqualTo("diciembre 2026");
        assertThat(rango.nombreArchivo()).isEqualTo("ordenfix-export-2026-12.xlsx");
    }

    @Test
    void theMonthFollowsTheBusinessDayNotUtc() {
        // 01:00 UTC on 1 December is still 30 November (22:00) in Buenos Aires.
        var rango = RangoExport.de(PeriodoExport.MES_ACTUAL, calendario("2026-12-01T01:00:00Z"));

        assertThat(rango.desde()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(rango.etiqueta()).isEqualTo("noviembre 2026");
    }

    @Test
    void wholeHistoryHasNoBoundsAndAFileNameWithToday() {
        var rango = RangoExport.de(PeriodoExport.TODO, calendario("2026-12-18T17:35:00Z"));

        assertThat(rango.acotado()).isFalse();
        assertThat(rango.desde()).isNull();
        assertThat(rango.hasta()).isNull();
        assertThat(rango.desdeHora()).isNull();
        assertThat(rango.etiqueta()).isEqualTo("todo el historial");
        assertThat(rango.nombreArchivo()).isEqualTo("ordenfix-export-historial-2026-12-18.xlsx");
    }
}
