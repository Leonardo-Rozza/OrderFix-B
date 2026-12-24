package com.leonardorozza.mvgrreparacionesbackend.reportes;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoMovimientoStock;
import com.leonardorozza.mvgrreparacionesbackend.reportes.ReporteRepository.ArticuloActivo;
import com.leonardorozza.mvgrreparacionesbackend.reportes.ReposicionResponse.*;
import com.leonardorozza.mvgrreparacionesbackend.service.precios.PreciosContexto;
import com.leonardorozza.mvgrreparacionesbackend.service.precios.PreciosService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** What to buy again, by when, and what does not move. ADMIN only; the caller enforces the role. */
@Service
@RequiredArgsConstructor
public class ReposicionService {

    /** Days on the shelf needed to say that a product does not move. */
    static final int DIAS_QUIETO = 30;
    private static final int DEMORA_MAXIMA = 90;
    private static final int QUIETOS_LISTADOS = 100;

    private final ReporteRepository repository;
    private final PreciosService preciosService;
    private final TenantService tenantService;
    private final BusinessCalendar calendar;
    private final InicioHistorial inicioHistorial;

    /** One snapshot for all its queries: a sale made meanwhile cannot be in the stock and not in the history. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ReposicionResponse obtener(int demora, FiltroReporte filtro) {
        if (demora < 0 || demora > DEMORA_MAXIMA) {
            throw new BadRequestException("PARAMETRO_INVALIDO", "La demora del proveedor tiene que estar entre 0 y 90 días.");
        }
        Long tallerId = tenantService.currentTallerId();
        LocalDate hoy = calendar.hoy();
        LocalDateTime ahora = calendar.ahoraGuardado();
        LocalDateTime ventana = ultima(ahora.minusDays(Reposicion.DIAS_VENTANA), calendar.inicioDelDia(inicioHistorial.dia()));
        LocalDateTime primeraVenta = repository.primeraVenta(tallerId);
        PreciosContexto precios = preciosService.contexto(tallerId);
        Map<Long, List<MovimientoReporte>> movimientos = repository.movimientosDesde(tallerId, ventana).stream()
                .collect(Collectors.groupingBy(MovimientoReporte::articuloId));

        // A workshop that began to sell at the counter this month has not recorded a month without sales.
        LocalDate quietosDesde = calendar.diaDe(
                primeraVenta == null ? ventana : ultima(ventana, primeraVenta)).plusDays(DIAS_QUIETO);
        boolean sePuedenVerQuietos = !quietosDesde.isAfter(hoy);

        List<Compra> comprar = new ArrayList<>();
        List<Quieto> quietos = new ArrayList<>();
        int masAdelante = 0;
        int faltanDatos = 0;
        for (ArticuloActivo articulo : repository.articulosActivos(tallerId)) {
            if (!filtro.acepta(articulo.id(), articulo.categoria())) {
                continue;
            }
            List<MovimientoReporte> suyos = movimientos.getOrDefault(articulo.id(), List.of());
            LocalDateTime desde = articulo.creado() == null ? ventana : ultima(ventana, articulo.creado());
            Reposicion reposicion = Reposicion.calcular(articulo.stock(), articulo.stockMinimo(), suyos, desde,
                    primeraVenta == null ? null : ultima(desde, primeraVenta), ahora, hoy, demora);
            BigDecimal costo = precios.costoEnPesos(articulo.costo(), articulo.costoUsd());
            boolean conFecha = reposicion.estado() == Reposicion.Estado.CON_FECHA;

            if (reposicion.estado() == Reposicion.Estado.FALTAN_DATOS) {
                faltanDatos++;
            }
            if (reposicion.pedirPorMinimo()
                    || conFecha && !reposicion.comprarEl().isAfter(hoy.plusDays(Reposicion.DIAS_COBERTURA))) {
                comprar.add(compra(articulo, reposicion, hoy, costo));
            } else if (conFecha) {
                masAdelante++;
            }
            if (sePuedenVerQuietos && articulo.stock() > 0 && noSeMovio(suyos)
                    && Reposicion.diasConStock(articulo.stock(), suyos, desde, ahora) >= DIAS_QUIETO) {
                quietos.add(new Quieto(articulo.id(), articulo.nombre(), articulo.categoria(), articulo.stock(),
                        por(costo, articulo.stock())));
            }
        }
        comprar.sort(Comparator.comparing(Compra::comprarEl)
                .thenComparing(Compra::seAcaba, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Compra::nombre, String.CASE_INSENSITIVE_ORDER));
        quietos.sort(Comparator.comparing(Quieto::costo, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Quieto::nombre, String.CASE_INSENSITIVE_ORDER));

        return new ReposicionResponse((int) Math.round(Reposicion.dias(ventana, ahora)), demora,
                Reposicion.DIAS_COBERTURA, comprar, masAdelante, faltanDatos,
                sumar(comprar.stream().map(Compra::costo).toList()),
                (int) comprar.stream().filter(compra -> compra.costo() == null).count(),
                sePuedenVerQuietos ? null : quietosDesde,
                quietos.stream().limit(QUIETOS_LISTADOS).toList(), quietos.size(),
                sumar(quietos.stream().map(Quieto::costo).toList()),
                (int) quietos.stream().filter(quieto -> quieto.costo() == null).count());
    }

    /** Units taken out by hand also count as movement: some workshops discount this way what they sell. */
    private static boolean noSeMovio(List<MovimientoReporte> movimientos) {
        return movimientos.stream().noneMatch(m -> m.delta() < 0);
    }

    private static Compra compra(ArticuloActivo a, Reposicion r, LocalDate hoy, BigDecimal costo) {
        boolean conRitmo = r.estado() == Reposicion.Estado.CON_FECHA;
        return new Compra(a.id(), a.nombre(), a.categoria(), a.stock(), a.stockMinimo(),
                conRitmo ? Motivo.RITMO : Motivo.MINIMO, r.unidades(),
                conRitmo ? BigDecimal.valueOf(r.porDia() * Reposicion.DIAS_COBERTURA).setScale(1, RoundingMode.HALF_UP) : null,
                r.seAcaba(), conRitmo ? r.comprarEl() : hoy, r.prioridad(hoy), r.cantidad(),
                r.cantidad() == null ? null : por(costo, r.cantidad()));
    }

    private static BigDecimal por(BigDecimal costo, int unidades) {
        return costo == null ? null : costo.multiply(BigDecimal.valueOf(unidades));
    }

    /** null when nothing has a cost: unknown is not zero. */
    private static BigDecimal sumar(List<BigDecimal> costos) {
        return costos.stream().filter(Objects::nonNull).reduce(BigDecimal::add).orElse(null);
    }

    private static LocalDateTime ultima(LocalDateTime una, LocalDateTime otra) {
        return una.isAfter(otra) ? una : otra;
    }
}
