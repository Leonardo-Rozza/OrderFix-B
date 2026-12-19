package com.leonardorozza.mvgrreparacionesbackend.service.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.util.List;

/** Monthly summary for an ADMIN. Nulls are meaningful ("no figure"), so they are always serialized. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record GananciaMensualResponseDto(
        String mes,
        boolean enCurso,
        int reparaciones,
        BigDecimal total,
        BigDecimal costoRepuestos,
        BigDecimal ganancia,
        List<SinCosto> sinCosto,
        Anterior anterior,
        Comparacion comparacion,
        String sinComparacion) {

    public record SinCosto(Long id, String codigo, String equipo, int repuestosSinCosto) { }

    public record Anterior(String mes, int reparaciones, BigDecimal total, BigDecimal ganancia, int sinCosto) { }

    public record Comparacion(BigDecimal inflacion, Cifra total, Cifra ganancia) { }

    public record Cifra(BigDecimal anteriorAjustado, BigDecimal variacionReal) { }
}
