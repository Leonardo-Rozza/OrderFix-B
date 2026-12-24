package com.leonardorozza.mvgrreparacionesbackend.reportes;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.reportes.ReporteProductosResponse.*;
import com.leonardorozza.mvgrreparacionesbackend.reportes.ReporteRepository.Linea;
import com.leonardorozza.mvgrreparacionesbackend.reportes.ReporteRepository.Uso;
import com.leonardorozza.mvgrreparacionesbackend.shared.TextoBusqueda;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/** What sells most and least in a period. ADMIN only; the caller enforces the role. */
@Service
@RequiredArgsConstructor
public class ReporteProductosService {

    private final ReporteRepository repository;
    private final TenantService tenantService;
    private final BusinessCalendar calendar;
    private final InicioHistorial inicioHistorial;

    /** One snapshot for all its queries, so the parts always add up to the total. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ReporteProductosResponse obtener(LocalDate desde, LocalDate hasta, FiltroReporte filtro) {
        LocalDate hoy = calendar.hoy();
        LocalDateTime ahora = calendar.ahoraGuardado();
        PeriodoReporte periodo = PeriodoReporte.de(desde, hasta, hoy);
        PeriodoReporte anterior = periodo.anterior();
        boolean enCurso = hasta.equals(hoy);
        LocalDateTime primeraVenta = repository.primeraVenta(tenantService.currentTallerId());
        LocalDate ventasDesde = primeraVenta == null ? null : calendar.diaDe(primeraVenta);
        List<Linea> lineas = lineas(desde, finDelDia(hasta), filtro);
        LocalDateTime finAnterior = enCurso
                ? calendar.inicioDelDia(anterior.hasta()).plus(Duration.between(calendar.inicioDelDia(hoy), ahora))
                : finDelDia(anterior.hasta());

        SortedMap<LocalDate, Acumulado> dias = new TreeMap<>();
        Map<Object, Fila> filas = new LinkedHashMap<>();
        for (Linea linea : lineas) {
            dias.computeIfAbsent(calendar.diaDe(linea.fecha()), dia -> new Acumulado()).sumar(linea);
            filas.computeIfAbsent(clave(linea), clave -> new Fila(
                    linea.articuloId(), linea.nombre(), linea.categoria(), linea.stock())).vendido.sumar(linea);
        }
        for (Uso uso : usoEnReparaciones(periodo)) {
            if (uso.delta() < 0 && filtro.acepta(uso.articuloId(), uso.categoria())) {
                filas.computeIfAbsent(uso.articuloId(), clave -> new Fila(
                        uso.articuloId(), uso.nombre(), uso.categoria(), uso.stock())).enReparaciones = -uso.delta();
            }
        }
        return new ReporteProductosResponse(desde, hasta, calendar.ahora(), enCurso, totales(lineas),
                new Anterior(anterior.desde(), anterior.hasta(),
                        ventasDesde != null && !ventasDesde.isAfter(anterior.desde()),
                        totales(lineas(anterior.desde(), finAnterior, filtro))),
                ventasDesde, inicioHistorial.dia(),
                dias.entrySet().stream()
                        .map(dia -> new Dia(dia.getKey(), dia.getValue().unidades, dia.getValue().vendido)).toList(),
                filas.values().stream().map(Fila::aProducto).sorted(MAS_VENDIDOS).toList());
    }

    private static final Comparator<Producto> MAS_VENDIDOS = Comparator.comparingLong(Producto::unidades)
            .thenComparing(Producto::vendido).thenComparingLong(Producto::enReparaciones).reversed()
            .thenComparing(Producto::nombre, String.CASE_INSENSITIVE_ORDER);

    private LocalDateTime finDelDia(LocalDate dia) {
        return calendar.inicioDelDia(dia.plusDays(1));
    }

    private List<Linea> lineas(LocalDate desde, LocalDateTime fin, FiltroReporte filtro) {
        return repository.lineasVendidas(tenantService.currentTallerId(), calendar.inicioDelDia(desde), fin).stream()
                .filter(linea -> filtro.acepta(linea.articuloId(), linea.categoria())).toList();
    }

    private List<Uso> usoEnReparaciones(PeriodoReporte periodo) {
        return repository.uso(tenantService.currentTallerId(), Reposicion.EN_REPARACIONES,
                calendar.inicioDelDia(periodo.desde()), finDelDia(periodo.hasta()));
    }

    /** Loose items with the same name are the same product, however it was typed. */
    private static Object clave(Linea linea) {
        return linea.articuloId() != null ? linea.articuloId() : TextoBusqueda.normalizar(linea.nombre());
    }

    private static Totales totales(List<Linea> lineas) {
        Acumulado total = new Acumulado();
        Set<Long> ventas = new HashSet<>();
        for (Linea linea : lineas) {
            total.sumar(linea);
            ventas.add(linea.ventaId());
        }
        return new Totales(ventas.size(), total.unidades, total.vendido, total.ganancia, total.unidadesSinCosto);
    }

    private static final class Acumulado {
        private long unidades;
        private long unidadesSinCosto;
        private BigDecimal vendido = BigDecimal.ZERO;
        private BigDecimal ganancia;

        private void sumar(Linea linea) {
            BigDecimal cantidad = BigDecimal.valueOf(linea.cantidad());
            unidades += linea.cantidad();
            vendido = vendido.add(linea.precio().multiply(cantidad));
            if (linea.costo() == null) {
                unidadesSinCosto += linea.cantidad();
            } else {
                BigDecimal propia = linea.precio().subtract(linea.costo()).multiply(cantidad);
                ganancia = ganancia == null ? propia : ganancia.add(propia);
            }
        }
    }

    private static final class Fila {
        private final Long articuloId;
        private final String nombre;
        private final String categoria;
        private final Integer stock;
        private final Acumulado vendido = new Acumulado();
        private long enReparaciones;

        private Fila(Long articuloId, String nombre, String categoria, Integer stock) {
            this.articuloId = articuloId;
            this.nombre = nombre;
            this.categoria = categoria;
            this.stock = stock;
        }

        private Producto aProducto() {
            return new Producto(articuloId, nombre, categoria, stock, vendido.unidades, vendido.vendido,
                    vendido.ganancia, vendido.unidadesSinCosto, enReparaciones);
        }
    }
}
