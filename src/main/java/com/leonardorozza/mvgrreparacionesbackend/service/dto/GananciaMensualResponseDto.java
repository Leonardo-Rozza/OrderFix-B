package com.leonardorozza.mvgrreparacionesbackend.service.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Summary of a month or of a day range for an ADMIN ({@code mes} is null for a range). Nulls are meaningful ("no figure"), so they are always serialized. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record GananciaMensualResponseDto(
        String mes,
        LocalDate desde,
        LocalDate hasta,
        boolean enCurso,
        int reparaciones,
        BigDecimal total,
        BigDecimal costoRepuestos,
        BigDecimal ganancia,
        List<SinCosto> sinCosto,
        Anterior anterior,
        Comparacion comparacion,
        String sinComparacion,
        Estimacion estimacionDisponible,
        Ventas ventas) {

    /**
     * Counter sales of the period, apart from the repairs: they are not part of {@code total} nor of the comparison.
     * {@code costo} and {@code ganancia} cover only the products with a known cost; {@code sinCosto} counts the others.
     */
    public record Ventas(long cantidad, BigDecimal total, BigDecimal costo, BigDecimal ganancia, long sinCosto) { }

    public record SinCosto(Long id, String codigo, String equipo, int repuestosSinCosto) { }

    public record Anterior(String mes, int reparaciones, BigDecimal total, BigDecimal ganancia, int sinCosto) { }

    /** {@code estimada} means {@code inflacion} is the rate of {@code inflacionDe} (YYYY-MM), not the month's own. */
    public record Comparacion(BigDecimal inflacion, boolean estimada, String inflacionDe, Cifra total, Cifra ganancia) { }

    /** An estimate the caller may request: the previous month's published rate. */
    public record Estimacion(String mes, BigDecimal inflacion) { }

    public record Cifra(BigDecimal anteriorAjustado, BigDecimal variacionReal) { }
}
