package com.leonardorozza.mvgrreparacionesbackend.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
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

    public BusinessCalendar(Clock clock,
                            @Value("${app.business-zone:America/Argentina/Buenos_Aires}") String zone) {
        this.clock = clock;
        this.zone = ZoneId.of(zone);
    }

    public LocalDate hoy() {
        return LocalDate.now(clock.withZone(zone));
    }

    public ZoneId zone() {
        return zone;
    }
}
