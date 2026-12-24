package com.leonardorozza.mvgrreparacionesbackend.reportes;

import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;

/** Days of a report, both ends included. */
public record PeriodoReporte(LocalDate desde, LocalDate hasta) {

    /** Same limit and codes as Ganancias: both share the period of the screen. */
    private static final int MAX_DIAS = 366;

    static PeriodoReporte de(LocalDate desde, LocalDate hasta, LocalDate hoy) {
        if (hasta.isBefore(desde)) {
            throw new BadRequestException("RANGO_INVALIDO", "El día de inicio no puede ser posterior al de fin.");
        }
        if (hasta.isAfter(hoy)) {
            throw new BadRequestException("RANGO_FUTURO", "No hay datos de días que todavía no pasaron.");
        }
        PeriodoReporte periodo = new PeriodoReporte(desde, hasta);
        if (periodo.dias() > MAX_DIAS) {
            throw new BadRequestException("RANGO_MUY_LARGO", "El rango puede abarcar como máximo 366 días.");
        }
        return periodo;
    }

    long dias() {
        return ChronoUnit.DAYS.between(desde, hasta) + 1;
    }

    /**
     * What it is compared with. A month, whole or up to today, against the same days of the month before: people
     * compare December with November, not with "the previous 24 days". Any other range, against the days before it.
     */
    PeriodoReporte anterior() {
        YearMonth mes = YearMonth.from(desde);
        if (desde.getDayOfMonth() == 1 && mes.equals(YearMonth.from(hasta))) {
            YearMonth previo = mes.minusMonths(1);
            LocalDate fin = hasta.equals(mes.atEndOfMonth()) ? previo.atEndOfMonth()
                    : previo.atDay(Math.min(hasta.getDayOfMonth(), previo.lengthOfMonth()));
            return new PeriodoReporte(previo.atDay(1), fin);
        }
        return new PeriodoReporte(desde.minusDays(dias()), desde.minusDays(1));
    }
}
