package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Set;

/**
 * What "waiting for the customer" means, in one place: the dashboard and the list of customers to notify
 * read the same states and the same seven days, so their numbers cannot drift apart.
 */
public final class AvisoReglas {

    /** A ready order waiting for pickup longer than this is "demorado", and its customer deserves a reminder. */
    public static final int DIAS_DEMORA = 7;

    /** Finished but not yet picked up. */
    public static final Set<EstadoReparacion> LISTOS =
            EnumSet.of(EstadoReparacion.COMPLETADO, EstadoReparacion.LISTO_SIN_REPARAR);

    /** Orders waiting for the customer's answer to a budget. */
    public static final Set<EstadoReparacion> ESPERANDO_CLIENTE =
            EnumSet.of(EstadoReparacion.PRESUPUESTADO, EstadoReparacion.ESPERANDO_ADICIONAL);

    /** The four states in which the customer must hear from the workshop. */
    public static final Set<EstadoReparacion> CON_AVISO = EnumSet.copyOf(
            java.util.stream.Stream.concat(ESPERANDO_CLIENTE.stream(), LISTOS.stream()).toList());

    private AvisoReglas() {
    }

    /** A notice at or before this instant is old enough to be reminded; same start-of-day rule as the dashboard. */
    public static LocalDateTime corteRecordatorio(BusinessCalendar calendario) {
        return calendario.inicioDelDia(calendario.hoy().minusDays(DIAS_DEMORA));
    }
}
