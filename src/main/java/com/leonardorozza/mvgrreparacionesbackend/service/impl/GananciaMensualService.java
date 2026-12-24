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
import com.leonardorozza.mvgrreparacionesbackend.service.dto.GananciaMensualResponseDto.Estimacion;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.GananciaMensualResponseDto.SinCosto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.GananciaMensualResponseDto.Ventas;
import com.leonardorozza.mvgrreparacionesbackend.service.finanzas.ComparacionInflacion;
import com.leonardorozza.mvgrreparacionesbackend.service.finanzas.GananciaOrden;
import com.leonardorozza.mvgrreparacionesbackend.ventas.persistence.VentaItemRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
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
    private static final Pattern FORMATO_DIA = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern FORMATO = Pattern.compile("\\d{4}-(0[1-9]|1[0-2])");

    private final ReparacionRepository reparacionRepository;
    private final InflacionMensualRepository inflacionRepository;
    private final VentaItemRepository ventaItemRepository;
    private final TenantService tenantService;
    private final BusinessCalendar businessCalendar;

    /** One month of delivered repairs; {@code ganancia} is {@code null} when no repair has every cost. */
    private record Resumen(int reparaciones, BigDecimal total, BigDecimal costoRepuestos,
                           BigDecimal ganancia, List<SinCosto> sinCosto) { }

    /** Longest range a caller can ask for, in inclusive days. */
    static final int MAX_DIAS_RANGO = 366;

    /**
     * Either a month ({@code mes}, default the current one) or an inclusive day range ({@code desde} and
     * {@code hasta}, both required together); the two are mutually exclusive. All validation happens here.
     */
    @Transactional(readOnly = true)
    public GananciaMensualResponseDto obtener(String mes, String desde, String hasta, String inflacionEstimada) {
        boolean estimar = flag(inflacionEstimada);
        if (desde == null && hasta == null) {
            return obtenerMes(mes, estimar);
        }
        if (mes != null) {
            throw rangoInvalido("Elegí un mes o un rango de días, no las dos cosas a la vez.");
        }
        if (desde == null || hasta == null) {
            throw rangoInvalido("Para ver un rango hay que indicar el día de inicio y el de fin.");
        }
        return obtenerRango(fecha(desde), fecha(hasta));
    }

    private GananciaMensualResponseDto obtenerRango(LocalDate desde, LocalDate hasta) {
        if (hasta.isBefore(desde)) {
            throw rangoInvalido("El día de inicio no puede ser posterior al de fin.");
        }
        if (hasta.isAfter(businessCalendar.hoy())) {
            throw new BadRequestException("RANGO_FUTURO", "No hay datos de días que todavía no pasaron.");
        }
        if (ChronoUnit.DAYS.between(desde, hasta) + 1 > MAX_DIAS_RANGO) {
            throw new BadRequestException("RANGO_MUY_LARGO", "El rango puede abarcar como máximo 366 días.");
        }
        Resumen resumen = resumir(tenantService.currentTallerId(), desde, hasta);
        return new GananciaMensualResponseDto(
                null, desde, hasta, hasta.equals(businessCalendar.hoy()), resumen.reparaciones(), resumen.total(),
                resumen.costoRepuestos(), resumen.ganancia(), resumen.sinCosto(), null, null, "RANGO", null,
                ventas(tenantService.currentTallerId(), desde, hasta));
    }

    private GananciaMensualResponseDto obtenerMes(String mesSolicitado, boolean estimar) {
        YearMonth actual = YearMonth.from(businessCalendar.hoy());
        YearMonth mes = mesSolicitado == null ? actual : parsear(mesSolicitado, actual);
        Long tallerId = tenantService.currentTallerId();

        Resumen resumen = resumir(tallerId, mes);
        YearMonth mesAnterior = mes.minusMonths(1);
        Resumen anterior = resumir(tallerId, mesAnterior);
        boolean enCurso = mes.equals(actual);

        BigDecimal inflacion = null;
        String inflacionDe = null;
        Estimacion disponible = null;
        String motivo = null;
        if (enCurso) {
            motivo = "MES_EN_CURSO";
        } else if (anterior.reparaciones() == 0) {
            motivo = "SIN_MES_ANTERIOR";
        } else {
            inflacion = inflacionRepository.findById(mes.atDay(1)).map(i -> i.getValor()).orElse(null);
            if (inflacion == null) {
                BigDecimal tasaAnterior = inflacionRepository.findById(mesAnterior.atDay(1))
                        .map(i -> i.getValor()).orElse(null);
                if (tasaAnterior != null && estimar) {
                    inflacion = tasaAnterior;
                    inflacionDe = mesAnterior.toString();
                } else {
                    motivo = "INFLACION_PENDIENTE";
                    if (tasaAnterior != null) {
                        disponible = new Estimacion(mesAnterior.toString(), tasaAnterior);
                    }
                }
            }
        }

        Comparacion comparacion = null;
        if (motivo == null) {
            comparacion = new Comparacion(inflacion, inflacionDe != null, inflacionDe,
                    cifra(ComparacionInflacion.comparar(resumen.total(), anterior.total(), inflacion)),
                    resumen.sinCosto().isEmpty() && anterior.sinCosto().isEmpty()
                            && resumen.ganancia() != null && anterior.ganancia() != null
                            ? cifra(ComparacionInflacion.comparar(resumen.ganancia(), anterior.ganancia(), inflacion))
                            : null);
        }

        return new GananciaMensualResponseDto(
                mes.toString(), mes.atDay(1), mes.atEndOfMonth(), enCurso, resumen.reparaciones(), resumen.total(), resumen.costoRepuestos(),
                resumen.ganancia(), resumen.sinCosto(),
                new Anterior(mesAnterior.toString(), anterior.reparaciones(), anterior.total(),
                        anterior.ganancia(), anterior.sinCosto().size()),
                comparacion, motivo, disponible, ventas(tallerId, mes.atDay(1), mes.atEndOfMonth()));
    }

    /** Counter sales from {@code desde} to {@code hasta}, both inclusive; the profit is null when no product has a cost. */
    private Ventas ventas(Long tallerId, LocalDate desde, LocalDate hasta) {
        VentaItemRepository.Resumen resumen = ventaItemRepository.resumir(tallerId,
                businessCalendar.inicioDelDia(desde), businessCalendar.inicioDelDia(hasta.plusDays(1)));
        return new Ventas(resumen.getVentas(), resumen.getTotal(), resumen.getCosto(),
                resumen.getTotalConCosto() == null ? null : resumen.getTotalConCosto().subtract(resumen.getCosto()),
                resumen.getSinCosto());
    }

    private Resumen resumir(Long tallerId, YearMonth mes) {
        return resumir(tallerId, mes.atDay(1), mes.atEndOfMonth());
    }

    /** Delivered repairs from {@code desde} to {@code hasta}, both inclusive. */
    private Resumen resumir(Long tallerId, LocalDate desde, LocalDate hasta) {
        List<Reparacion> entregadas = reparacionRepository.findEntregadasEntre(
                tallerId, desde, hasta.plusDays(1));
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
        return new Resumen(entregadas.size(), total, costo, ganancia, sinCosto);
    }

    private static LocalDate fecha(String texto) {
        try {
            if (!FORMATO_DIA.matcher(texto).matches()) {
                throw new DateTimeParseException("format", texto, 0);
            }
            return LocalDate.parse(texto);
        } catch (DateTimeParseException invalida) {
            throw rangoInvalido("Las fechas tienen que tener el formato AAAA-MM-DD, por ejemplo 2026-11-25.");
        }
    }

    private static boolean flag(String texto) {
        if (texto == null || texto.equals("false")) {
            return false;
        }
        if (texto.equals("true")) {
            return true;
        }
        throw new BadRequestException("PARAMETRO_INVALIDO", "inflacionEstimada tiene que ser true o false.");
    }

    private static BadRequestException rangoInvalido(String mensaje) {
        return new BadRequestException("RANGO_INVALIDO", mensaje);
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
