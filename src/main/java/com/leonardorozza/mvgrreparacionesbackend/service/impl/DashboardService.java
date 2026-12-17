package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.security.RolActual;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.ArticuloRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.CobroRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.ReparacionAssembler;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.DashboardResponseDto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.DashboardResponseDto.Dinero;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.DashboardResponseDto.Taller;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.DashboardResponseDto.Tecnico;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class DashboardService {

    /** A ready order waiting for pickup longer than this is "demorado". */
    static final int DIAS_DEMORA = 7;
    private static final int DIAS_TIEMPO_PROMEDIO = 90;

    /** Finished but not yet picked up. */
    private static final Set<EstadoReparacion> LISTOS =
            EnumSet.of(EstadoReparacion.COMPLETADO, EstadoReparacion.LISTO_SIN_REPARAR);
    /** Orders whose price is final enough to be owed: pending money only counts from here on. */
    private static final Set<EstadoReparacion> TERMINADAS = EnumSet.of(
            EstadoReparacion.COMPLETADO, EstadoReparacion.LISTO_SIN_REPARAR, EstadoReparacion.ENTREGADO);
    /** Orders waiting for the customer's answer to a budget. */
    private static final Set<EstadoReparacion> ESPERANDO_CLIENTE =
            EnumSet.of(EstadoReparacion.PRESUPUESTADO, EstadoReparacion.ESPERANDO_ADICIONAL);

    private final ReparacionRepository reparacionRepository;
    private final SuscripcionRepository suscripcionRepository;
    private final ArticuloRepository articuloRepository;
    private final TenantService tenantService;
    private final ReparacionAssembler assembler;
    private final BusinessCalendar businessCalendar;
    private final CobroRepository cobroRepository;
    private final UserRepository userRepository;
    private final SubscriptionEntitlementService entitlementService;
    private final Clock clock;

    @Value("${plan.free.max-reparaciones-mes:25}")
    private int freeMaxReparacionesMes;

    @Transactional(readOnly = true)
    public DashboardResponseDto obtener() {
        Long tallerId = tenantService.currentTallerId();

        // One GROUP BY: every state is present, 0 when the workshop has none.
        Map<EstadoReparacion, Long> porEstado = new LinkedHashMap<>();
        for (EstadoReparacion estado : EstadoReparacion.values()) {
            porEstado.put(estado, 0L);
        }
        for (Object[] fila : reparacionRepository.contarPorEstado(tallerId)) {
            porEstado.put((EstadoReparacion) fila[0], ((Number) fila[1]).longValue());
        }
        long total = porEstado.values().stream().mapToLong(Long::longValue).sum();

        // Mes del negocio (Argentina), no del reloj del servidor.
        LocalDate hoy = businessCalendar.hoy();
        LocalDate primeroDelMes = hoy.withDayOfMonth(1);
        LocalDateTime inicioMes = businessCalendar.inicioDelDia(primeroDelMes);
        long esteMes = reparacionRepository.countByTallerIdAndCreatedAtAfter(tallerId, inicioMes);

        long listos = sumar(porEstado, LISTOS);
        long articulosStockBajo = articuloRepository.countStockBajo(tallerId);

        Suscripcion suscripcion = suscripcionRepository.findByTallerId(tallerId)
                .orElseThrow(() -> new ResourceNotFoundException("El taller no tiene una suscripción asociada."));
        var entitlement = entitlementService.resolve(suscripcion);
        Integer limite = entitlement.tieneAccesoPro() ? null : freeMaxReparacionesMes;
        // Same counter /api/suscripcion reports (its month is the UTC one; the Planes module owns that).
        long cupoUsado = YearMonth.now(clock).toString().equals(suscripcion.getConsumoMes())
                ? suscripcion.getReparacionesMes() : 0;

        var ultimas = assembler.responder(reparacionRepository.findTop5ByTallerIdOrderByIdDesc(tallerId));

        Dinero dinero = RolActual.esAdmin() ? dinero(tallerId, hoy, primeroDelMes, inicioMes) : null;

        return new DashboardResponseDto(
                porEstado,
                total,
                esteMes,
                listos,
                articulosStockBajo,
                entitlement.plan(),
                entitlement.estado(),
                limite,
                cupoUsado,
                ultimas,
                dinero,
                taller(tallerId, hoy, porEstado, listos),
                tecnicos(tallerId, primeroDelMes, inicioMes)
        );
    }

    private Dinero dinero(Long tallerId, LocalDate hoy, LocalDate primeroDelMes, LocalDateTime inicioMes) {
        BigDecimal cobradoHoy = cobroRepository.sumActivosEntre(tallerId,
                businessCalendar.inicioDelDia(hoy), businessCalendar.inicioDelDia(hoy.plusDays(1)));
        BigDecimal cobradoMes = cobroRepository.sumActivosEntre(tallerId,
                inicioMes, businessCalendar.inicioDelDia(primeroDelMes.plusMonths(1)));

        BigDecimal pendiente = BigDecimal.ZERO;
        long conSaldo = 0;
        for (Object[] fila : reparacionRepository.totalesConSaldo(tallerId, TERMINADAS)) {
            BigDecimal saldo = decimal(fila[0]).subtract(decimal(fila[1]));
            if (saldo.signum() > 0) {
                pendiente = pendiente.add(saldo);
                conSaldo++;
            }
        }

        List<BigDecimal> entregadas = reparacionRepository.totalesDeEntregadas(
                tallerId, primeroDelMes, primeroDelMes.plusMonths(1));
        BigDecimal ticket = entregadas.isEmpty() ? null
                : entregadas.stream().map(DashboardService::decimal).reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(entregadas.size()), 2, RoundingMode.HALF_UP);

        return new Dinero(decimal(cobradoHoy), decimal(cobradoMes), pendiente, conSaldo, ticket, entregadas.size());
    }

    private Taller taller(Long tallerId, LocalDate hoy, Map<EstadoReparacion, Long> porEstado, long listos) {
        Set<EstadoReparacion> enTaller = EnumSet.noneOf(EstadoReparacion.class);
        long activas = 0;
        for (EstadoReparacion estado : EstadoReparacion.values()) {
            if (!estado.esCerrado()) {
                activas += porEstado.get(estado);
                if (!LISTOS.contains(estado)) {
                    enTaller.add(estado);
                }
            }
        }
        long atrasadas = reparacionRepository.contarAtrasadas(tallerId, enTaller, hoy);
        // No state history exists: "ready since" is the order's last change, which stops moving once it is ready.
        long demorados = reparacionRepository.countByTallerIdAndEstadoInAndUpdatedAtBefore(tallerId, LISTOS,
                businessCalendar.inicioDelDia(hoy.minusDays(DIAS_DEMORA)));
        long esperando = reparacionRepository.contarEsperandoRespuesta(
                tallerId, ESPERANDO_CLIENTE, LocalDateTime.now(clock));

        long dias = 0;
        long entregadas = 0;
        for (Object[] fila : reparacionRepository.fechasDeEntregadasDesde(
                tallerId, hoy.minusDays(DIAS_TIEMPO_PROMEDIO))) {
            dias += ChronoUnit.DAYS.between((LocalDate) fila[0], (LocalDate) fila[1]);
            entregadas++;
        }
        BigDecimal promedio = entregadas == 0 ? null
                : BigDecimal.valueOf(dias).divide(BigDecimal.valueOf(entregadas), 1, RoundingMode.HALF_UP);

        return new Taller(activas, atrasadas, listos, demorados, DIAS_DEMORA, esperando, promedio);
    }

    private List<Tecnico> tecnicos(Long tallerId, LocalDate primeroDelMes, LocalDateTime inicioMes) {
        Set<EstadoReparacion> cerrados = EnumSet.noneOf(EstadoReparacion.class);
        for (EstadoReparacion estado : EstadoReparacion.values()) {
            if (estado.esCerrado()) {
                cerrados.add(estado);
            }
        }
        Map<Long, Long> activas = porTecnico(reparacionRepository.activasPorTecnico(tallerId, cerrados));
        Map<Long, Long> terminadas = porTecnico(
                reparacionRepository.terminadasPorTecnico(tallerId, LISTOS, primeroDelMes, inicioMes));

        Map<Long, String> nombres = new HashMap<>();
        for (User usuario : userRepository.findAllByTallerId(tallerId)) {
            nombres.put(usuario.getId(), usuario.getUsername());
        }

        List<Tecnico> resultado = new ArrayList<>();
        Set<Long> ids = new java.util.LinkedHashSet<>(activas.keySet());
        ids.addAll(terminadas.keySet());
        for (Long id : ids) {
            if (id == null && activas.getOrDefault(null, 0L) == 0) {
                continue; // "Sin asignar" only shows while there is active unassigned work
            }
            resultado.add(new Tecnico(id,
                    id == null ? "Sin asignar" : nombres.getOrDefault(id, "Usuario"),
                    activas.getOrDefault(id, 0L), terminadas.getOrDefault(id, 0L)));
        }
        resultado.sort(Comparator.comparingLong(Tecnico::activas).reversed()
                .thenComparing(Tecnico::nombre, String.CASE_INSENSITIVE_ORDER));
        return resultado;
    }

    private static Map<Long, Long> porTecnico(List<Object[]> filas) {
        Map<Long, Long> resultado = new HashMap<>();
        for (Object[] fila : filas) {
            resultado.put(fila[0] == null ? null : ((Number) fila[0]).longValue(), ((Number) fila[1]).longValue());
        }
        return resultado;
    }

    private static long sumar(Map<EstadoReparacion, Long> porEstado, Set<EstadoReparacion> estados) {
        return estados.stream().mapToLong(e -> porEstado.getOrDefault(e, 0L)).sum();
    }

    private static BigDecimal decimal(Object valor) {
        if (valor == null) {
            return BigDecimal.ZERO;
        }
        return valor instanceof BigDecimal b ? b : new BigDecimal(valor.toString());
    }
}
