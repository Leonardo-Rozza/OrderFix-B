package com.leonardorozza.mvgrreparacionesbackend.service.bcra.catchup;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.CotizacionDolarRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.InflacionMensualRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dolar.DolarSyncJob;
import com.leonardorozza.mvgrreparacionesbackend.service.inflacion.InflacionSyncJob;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.function.BooleanSupplier;

/**
 * Runs the daily central bank jobs that were missed while the service was asleep or down: the host stops an idle
 * service, and a stopped service has no 17:40 nor 20:15. Once per start, in the scheduler thread so the start does not
 * wait for the source, and only when a value that should already be published is missing.
 */
@Component
@ConditionalOnProperty(name = "bcra.catch-up.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class BcraCatchUp {

    /** From the hour of the daily dollar job on, today's rate is expected too. */
    private static final LocalTime DOLLAR_JOB_TIME = LocalTime.of(20, 15);

    private final DolarSyncJob dolarJob;
    private final InflacionSyncJob inflacionJob;
    private final CotizacionDolarRepository dolarRepository;
    private final InflacionMensualRepository inflacionRepository;
    private final BusinessCalendar calendar;

    /** No cron nor fixed delay: Spring runs it a single time. */
    @Scheduled(initialDelayString = "${bcra.catch-up.delay:5s}")
    public void ponerAlDia() {
        runIfBehind("Dollar rate", this::dollarBehind, dolarJob::sincronizar);
        runIfBehind("Inflation", this::inflationBehind, inflacionJob::sincronizar);
    }

    /** The jobs handle their own failures; this covers the read that decides. */
    private static void runIfBehind(String name, BooleanSupplier behind, Runnable job) {
        try {
            if (behind.getAsBoolean()) {
                log.info("{} is behind: syncing after the start.", name);
                job.run();
            }
        } catch (RuntimeException failure) {
            log.warn("{} catch-up failed ({}).", name, FailureCause.of(failure));
        }
    }

    /** A bank holiday counts as missing: that costs one extra request per start, never a wrong value. */
    private boolean dollarBehind() {
        LocalDate expected = lastPublishedWeekday(calendar.ahora());
        return dolarRepository.findFirstByOrderByFechaDesc()
                .map(newest -> newest.getFecha().isBefore(expected))
                .orElse(true);
    }

    private static LocalDate lastPublishedWeekday(LocalDateTime now) {
        LocalDate day = now.toLocalTime().isBefore(DOLLAR_JOB_TIME) ? now.toLocalDate().minusDays(1) : now.toLocalDate();
        while (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) {
            day = day.minusDays(1);
        }
        return day;
    }

    /** Last month comes out around mid-month: until then every start asks once. */
    private boolean inflationBehind() {
        return !inflacionRepository.existsById(calendar.hoy().withDayOfMonth(1).minusMonths(1));
    }
}
