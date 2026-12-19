package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.InflacionMensualRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.GananciaMensualResponseDto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.GananciaMensualResponseDto.Anterior;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.GananciaMensualResponseDto.Cifra;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.GananciaMensualResponseDto.Comparacion;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.GananciaMensualResponseDto.SinCosto;
import com.leonardorozza.mvgrreparacionesbackend.service.finanzas.ComparacionInflacion;
import com.leonardorozza.mvgrreparacionesbackend.service.finanzas.GananciaOrden;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/** Monthly worked total and profit against inflation. ADMIN only; the caller enforces the role. */
@Service
@RequiredArgsConstructor
public class GananciaMensualService {

    static final YearMonth PRIMER_MES = YearMonth.of(2020, 1);
    private static final Pattern FORMATO = Pattern.compile("\\d{4}-(0[1-9]|1[0-2])");

    private final ReparacionRepository reparacionRepository;
    private final InflacionMensualRepository inflacionRepository;
    private final TenantService tenantService;
    private final BusinessCalendar businessCalendar;

    /** One month of delivered repairs; {@code ganancia} is {@code null} when no repair has every cost. */
    private record Resumen(YearMonth mes, int reparaciones, BigDecimal total, BigDecimal costoRepuestos,
                           BigDecimal ganancia, List<SinCosto> sinCosto) { }

    @Transactional(readOnly = true)
    public GananciaMensualResponseDto obtener(String mesSolicitado) {
        YearMonth actual = YearMonth.from(businessCalendar.hoy());
        YearMonth mes = mesSolicitado == null ? actual : parsear(mesSolicitado, actual);
        Long tallerId = tenantService.currentTallerId();

        Resumen resumen = resumir(tallerId, mes);
        Resumen anterior = resumir(tallerId, mes.minusMonths(1));
        boolean enCurso = mes.equals(actual);

        BigDecimal inflacion = null;
        String motivo = null;
        if (enCurso) {
            motivo = "MES_EN_CURSO";
        } else if (anterior.reparaciones() == 0) {
            motivo = "SIN_MES_ANTERIOR";
        } else {
            inflacion = inflacionRepository.findById(mes.atDay(1)).map(i -> i.getValor()).orElse(null);
            if (inflacion == null) {
                motivo = "INFLACION_PENDIENTE";
            }
        }

        Comparacion comparacion = null;
        if (motivo == null) {
            comparacion = new Comparacion(inflacion,
                    cifra(ComparacionInflacion.comparar(resumen.total(), anterior.total(), inflacion)),
                    resumen.sinCosto().isEmpty() && anterior.sinCosto().isEmpty()
                            && resumen.ganancia() != null && anterior.ganancia() != null
                            ? cifra(ComparacionInflacion.comparar(resumen.ganancia(), anterior.ganancia(), inflacion))
                            : null);
        }

        return new GananciaMensualResponseDto(
                mes.toString(), enCurso, resumen.reparaciones(), resumen.total(), resumen.costoRepuestos(),
                resumen.ganancia(), resumen.sinCosto(),
                new Anterior(anterior.mes().toString(), anterior.reparaciones(), anterior.total(),
                        anterior.ganancia(), anterior.sinCosto().size()),
                comparacion, motivo);
    }

    private Resumen resumir(Long tallerId, YearMonth mes) {
        List<Reparacion> entregadas = reparacionRepository.findEntregadasEntre(
                tallerId, mes.atDay(1), mes.plusMonths(1).atDay(1));
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal costo = BigDecimal.ZERO;
        BigDecimal ganancia = null;
        List<SinCosto> sinCosto = new ArrayList<>();
        for (Reparacion reparacion : entregadas) {
            GananciaOrden orden = GananciaOrden.calcular(
                    reparacion.calcularTotal(), reparacion.getRepuestos(), repuesto -> null);
            total = total.add(orden.total());
            if (orden.ganancia() == null) {
                var equipo = reparacion.getEquipo();
                sinCosto.add(new SinCosto(reparacion.getId(), reparacion.getNumeroOrden(),
                        (equipo.getMarca() + " " + equipo.getModelo()).trim(), orden.repuestosSinCosto().size()));
            } else {
                costo = costo.add(orden.costoRepuestos());
                ganancia = Optional.ofNullable(ganancia).orElse(BigDecimal.ZERO).add(orden.ganancia());
            }
        }
        return new Resumen(mes, entregadas.size(), total, costo, ganancia, sinCosto);
    }

    private static YearMonth parsear(String texto, YearMonth actual) {
        YearMonth mes;
        try {
            if (!FORMATO.matcher(texto).matches()) {
                throw new DateTimeParseException("format", texto, 0);
            }
            mes = YearMonth.parse(texto);
        } catch (DateTimeParseException invalido) {
            throw new BadRequestException("MES_INVALIDO", "El mes tiene que tener el formato AAAA-MM, por ejemplo 2026-11.");
        }
        if (mes.isAfter(actual)) {
            throw new BadRequestException("MES_FUTURO", "No hay datos de un mes que todavía no empezó.");
        }
        if (mes.isBefore(PRIMER_MES)) {
            throw new BadRequestException("MES_MUY_ANTIGUO", "Solo se puede consultar desde enero de 2020.");
        }
        return mes;
    }

    private static Cifra cifra(ComparacionInflacion.Cifra cifra) {
        return new Cifra(cifra.anteriorAjustado(), cifra.variacionReal());
    }
}
