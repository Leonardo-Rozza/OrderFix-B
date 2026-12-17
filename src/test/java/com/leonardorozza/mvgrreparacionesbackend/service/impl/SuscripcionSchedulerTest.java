package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The cron compares the Argentine date; it only persists what the entitlement policy already applies. */
class SuscripcionSchedulerTest {

    @Test
    void closesTheTrialsEndedBeforeTheArgentineToday() {
        var repository = mock(SuscripcionRepository.class);
        // 2026-12-17 02:00 UTC is still 2026-12-16 23:00 in Buenos Aires.
        var clock = Clock.fixed(Instant.parse("2026-12-17T02:00:00Z"), ZoneOffset.UTC);
        var scheduler = new SuscripcionScheduler(repository,
                new BusinessCalendar(clock, "America/Argentina/Buenos_Aires", ZoneOffset.UTC));
        var ended = Suscripcion.builder().estado(EstadoSuscripcion.TRIAL).build();
        when(repository.findByEstadoAndFechaFinTrialBefore(EstadoSuscripcion.TRIAL, LocalDate.of(2026, 12, 16)))
                .thenReturn(List.of(ended));

        scheduler.cerrarTrialsVencidos();

        verify(repository).findByEstadoAndFechaFinTrialBefore(EstadoSuscripcion.TRIAL, LocalDate.of(2026, 12, 16));
        assertThat(ended.getEstado()).isEqualTo(EstadoSuscripcion.ACTIVA);
    }
}
