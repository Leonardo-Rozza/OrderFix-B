package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Período del reporte ya resuelto contra el calendario del negocio, para que la verificación de capacidad
 * y el armado del libro trabajen sobre exactamente el mismo intervalo [desde, hasta).
 *
 * <p>{@code desde}/{@code hasta} filtran fechas (fecha de ingreso); {@code desdeHora}/{@code hastaHora} son
 * los mismos límites expresados como los LocalDateTime guardados (createdAt). Ambos son nulos en {@code TODO}.
 */
public record RangoExport(PeriodoExport periodo, LocalDate hoy, LocalDate desde, LocalDate hasta,
                          LocalDateTime desdeHora, LocalDateTime hastaHora) {

    private static final Locale AR = Locale.forLanguageTag("es-AR");
    private static final DateTimeFormatter MES_TEXTO = DateTimeFormatter.ofPattern("LLLL yyyy", AR);
    private static final DateTimeFormatter MES_ARCHIVO = DateTimeFormatter.ofPattern("yyyy-MM");

    public static RangoExport de(PeriodoExport periodo, BusinessCalendar calendario) {
        LocalDate hoy = calendario.hoy();
        LocalDate esteMes = hoy.withDayOfMonth(1);
        return switch (periodo) {
            case TODO -> todo(hoy);
            case MES_ACTUAL -> mes(periodo, hoy, esteMes, calendario);
            case MES_ANTERIOR -> mes(periodo, hoy, esteMes.minusMonths(1), calendario);
        };
    }

    public static RangoExport todo(LocalDate hoy) {
        return new RangoExport(PeriodoExport.TODO, hoy, null, null, null, null);
    }

    private static RangoExport mes(PeriodoExport periodo, LocalDate hoy, LocalDate inicio, BusinessCalendar calendario) {
        LocalDate fin = inicio.plusMonths(1);
        return new RangoExport(periodo, hoy, inicio, fin,
                calendario.inicioDelDia(inicio), calendario.inicioDelDia(fin));
    }

    public boolean acotado() {
        return periodo != PeriodoExport.TODO;
    }

    /** Texto para el encabezado del libro, p. ej. "diciembre 2026" o "todo el historial". */
    public String etiqueta() {
        return acotado() ? desde.format(MES_TEXTO) : "todo el historial";
    }

    /** Nombre del archivo: el mes para un período acotado; "historial" y la fecha de hoy para todo. */
    public String nombreArchivo() {
        return acotado()
                ? "ordenfix-export-" + desde.format(MES_ARCHIVO) + ".xlsx"
                : "ordenfix-export-historial-" + hoy + ".xlsx";
    }
}
