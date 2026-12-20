package com.leonardorozza.mvgrreparacionesbackend.service.bcra.catchup;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.CotizacionDolar;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.CotizacionDolarRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.InflacionMensualRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dolar.DolarSyncJob;
import com.leonardorozza.mvgrreparacionesbackend.service.inflacion.InflacionSyncJob;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BcraCatchUpTest {

    private static final ZoneId ARGENTINA = ZoneId.of("America/Argentina/Buenos_Aires");
    private static final String MONDAY_MORNING = "2026-12-21T08:00";

    private final DolarSyncJob dolarJob = mock(DolarSyncJob.class);
    private final InflacionSyncJob inflacionJob = mock(InflacionSyncJob.class);
    private final CotizacionDolarRepository dolar = mock(CotizacionDolarRepository.class);
    private final InflacionMensualRepository inflacion = mock(InflacionMensualRepository.class);

    @BeforeEach
    void everythingUpToDate() {
        newestDollar("2090-01-01");
        when(inflacion.existsById(LocalDate.of(2026, 11, 1))).thenReturn(true);
    }

    private void newestDollar(String day) {
        when(dolar.findFirstByOrderByFechaDesc()).thenReturn(Optional.of(
                new CotizacionDolar(LocalDate.parse(day), BigDecimal.TEN, LocalDateTime.MIN)));
    }

    private static BusinessCalendar calendar(String argentineTime) {
        Clock clock = Clock.fixed(LocalDateTime.parse(argentineTime).atZone(ARGENTINA).toInstant(), ZoneId.of("UTC"));
        return new BusinessCalendar(clock, ARGENTINA.getId(), ARGENTINA);
    }

    private BcraCatchUp at(String argentineTime) {
        return new BcraCatchUp(dolarJob, inflacionJob, dolar, inflacion, calendar(argentineTime));
    }

    @ParameterizedTest(name = "{0}, newest {1}: fetch {2}")
    @CsvSource({
            "2026-12-22T08:00, 2026-12-21, false", // Tuesday morning: Monday's rate is the last one out
            "2026-12-22T08:00, 2026-12-18, true",
            "2026-12-22T20:14, 2026-12-21, false", // the daily job has not run yet
            "2026-12-22T20:15, 2026-12-21, true",
            "2026-12-22T23:30, 2026-12-21, true",  // already the 23rd in UTC
            "2026-12-22T23:30, 2026-12-22, false",
            "2026-12-19T22:00, 2026-12-18, false", // Saturday night, Sunday and Monday morning: Friday is enough
            "2026-12-20T22:00, 2026-12-18, false",
            "2026-12-21T08:00, 2026-12-18, false",
            "2026-12-21T08:00, 2026-12-17, true",
    })
    void theDollarIsFetchedOnlyWhenAPublishedDayIsMissing(String now, String newest, boolean fetch) {
        newestDollar(newest);

        at(now).ponerAlDia();

        verify(dolarJob, fetch ? times(1) : never()).sincronizar();
        verify(inflacionJob, never()).sincronizar();
    }

    @Test
    void inflationIsFetchedWhileLastMonthIsMissing() {
        when(inflacion.existsById(LocalDate.of(2026, 11, 1))).thenReturn(false);

        at(MONDAY_MORNING).ponerAlDia();

        verify(inflacionJob).sincronizar();
        verify(dolarJob, never()).sincronizar();
    }

    @Test
    void anEmptyDatabaseFetchesBoth() {
        when(dolar.findFirstByOrderByFechaDesc()).thenReturn(Optional.empty());
        when(inflacion.existsById(LocalDate.of(2026, 11, 1))).thenReturn(false);

        at(MONDAY_MORNING).ponerAlDia();

        verify(dolarJob).sincronizar();
        verify(inflacionJob).sincronizar();
    }

    @Test
    void aFailureReadingOneDoesNotStopTheOtherNorTheStart() {
        when(dolar.findFirstByOrderByFechaDesc()).thenThrow(new DataAccessResourceFailureException("down"));
        when(inflacion.existsById(LocalDate.of(2026, 11, 1))).thenReturn(false);

        assertThatCode(() -> at(MONDAY_MORNING).ponerAlDia()).doesNotThrowAnyException();

        verify(inflacionJob).sincronizar();
    }

    private ApplicationContextRunner application() {
        newestDollar("2026-12-01");
        return new ApplicationContextRunner()
                .withUserConfiguration(Scheduling.class, BcraCatchUp.class)
                .withBean(DolarSyncJob.class, () -> dolarJob)
                .withBean(InflacionSyncJob.class, () -> inflacionJob)
                .withBean(CotizacionDolarRepository.class, () -> dolar)
                .withBean(InflacionMensualRepository.class, () -> inflacion)
                .withBean(BusinessCalendar.class, () -> calendar(MONDAY_MORNING));
    }

    @Test
    void itRunsOnceByItselfAfterTheStart() {
        application().withPropertyValues("bcra.catch-up.delay=10ms").run(context -> {
            verify(dolarJob, timeout(5_000)).sincronizar();
            verify(dolarJob, after(300).times(1)).sincronizar();
        });
    }

    @Test
    void itCanBeTurnedOff() {
        application().withPropertyValues("bcra.catch-up.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(BcraCatchUp.class));
    }

    @EnableScheduling
    static class Scheduling {
    }
}
