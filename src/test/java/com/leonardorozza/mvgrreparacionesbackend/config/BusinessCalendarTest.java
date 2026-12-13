package com.leonardorozza.mvgrreparacionesbackend.config;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BusinessCalendarTest {

    private static BusinessCalendar at(String instant, String zone) {
        return new BusinessCalendar(Clock.fixed(Instant.parse(instant), ZoneOffset.UTC), zone);
    }

    @Test
    void anOrderTakenAt2330InArgentinaIsDatedWithTheArgentineDayNotTheUtcOne() {
        // 23:30 ART on 12 Dec is 02:30 UTC on 13 Dec.
        assertThat(at("2026-12-13T02:30:00Z", "America/Argentina/Buenos_Aires").hoy()).isEqualTo(LocalDate.of(2026, 12, 12));
    }

    @Test
    void theDayRollsOverAtLocalMidnight() {
        assertThat(at("2026-12-13T02:59:59Z", "America/Argentina/Buenos_Aires").hoy()).isEqualTo(LocalDate.of(2026, 12, 12));
        assertThat(at("2026-12-13T03:00:00Z", "America/Argentina/Buenos_Aires").hoy()).isEqualTo(LocalDate.of(2026, 12, 13));
    }

    @Test
    void theZoneIsConfigurable() {
        assertThat(at("2026-12-13T02:30:00Z", "UTC").hoy()).isEqualTo(LocalDate.of(2026, 12, 13));
        assertThat(at("2026-12-13T02:30:00Z", "Asia/Tokyo").hoy()).isEqualTo(LocalDate.of(2026, 12, 13));
    }

    @Test
    void anInvalidZoneFailsAtStartup() {
        assertThatThrownBy(() -> at("2026-12-13T02:30:00Z", "Mars/Olympus")).isInstanceOf(RuntimeException.class);
    }
}
