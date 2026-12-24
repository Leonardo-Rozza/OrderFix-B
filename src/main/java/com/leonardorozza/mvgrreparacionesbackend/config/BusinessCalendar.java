package com.leonardorozza.mvgrreparacionesbackend.config;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * El "hoy" del negocio: el día calendario en la zona del taller, no en UTC. Un ingreso a las 23:30
 * en Argentina ya es el día siguiente en UTC, pero el taller lo vive (y lo imprime) como el día en
 * curso. Los instantes siguen en UTC; esto solo decide qué fecha (sin hora) corresponde a un momento.
 */
@Component
public class BusinessCalendar {

    private final Clock clock;
    private final ZoneId zone;
    /** Zona en la que se escriben los LocalDateTime de auditoría (createdAt): la del JVM. */
    private final ZoneId storageZone;

    @Autowired
    public BusinessCalendar(Clock clock,
                            @Value("${app.business-zone:America/Argentina/Buenos_Aires}") String zone) {
        this(clock, zone, ZoneId.systemDefault());
    }

    public BusinessCalendar(Clock clock, String zone, ZoneId storageZone) {
        this.clock = clock;
        this.zone = ZoneId.of(zone);
        this.storageZone = storageZone;
    }

    public LocalDate hoy() {
        return LocalDate.now(clock.withZone(zone));
    }

    /** Fecha y hora actuales del negocio (zona del taller), para rotular documentos generados. */
    public LocalDateTime ahora() {
        return LocalDateTime.now(clock.withZone(zone));
    }

    /**
     * Comienzo del día del negocio expresado como los LocalDateTime guardados: en un servidor UTC, el
     * día argentino empieza a las 03:00. Sirve para filtrar por día timestamps escritos en la zona del JVM.
     */
    public LocalDateTime inicioDelDia(LocalDate dia) {
        return dia.atStartOfDay(zone).withZoneSameInstant(storageZone).toLocalDateTime();
    }

    /** The business day of a stored LocalDateTime: the inverse of {@link #inicioDelDia}. */
    public LocalDate diaDe(LocalDateTime guardado) {
        return guardado.atZone(storageZone).withZoneSameInstant(zone).toLocalDate();
    }

    /** Now, expressed like the stored LocalDateTimes, to measure how long ago one of them was. */
    public LocalDateTime ahoraGuardado() {
        return LocalDateTime.now(clock.withZone(storageZone));
    }

    public ZoneId zone() {
        return zone;
    }
}
