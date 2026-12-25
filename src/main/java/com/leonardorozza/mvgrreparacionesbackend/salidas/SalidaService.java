package com.leonardorozza.mvgrreparacionesbackend.salidas;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.config.security.RolActual;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.*;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.MetodoPago;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanFeature;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.TallerRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.salidas.http.SalidaRequest;
import com.leonardorozza.mvgrreparacionesbackend.salidas.http.SalidaResponse;
import com.leonardorozza.mvgrreparacionesbackend.salidas.http.SalidasResumen;
import com.leonardorozza.mvgrreparacionesbackend.salidas.persistence.CategoriaSalida;
import com.leonardorozza.mvgrreparacionesbackend.salidas.persistence.Salida;
import com.leonardorozza.mvgrreparacionesbackend.salidas.persistence.SalidaRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.PlanFeatureService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/** What goes out of the workshop: expenses, purchases and withdrawals. It never touches stock nor Ganancias. */
@Service
@RequiredArgsConstructor
@Transactional
public class SalidaService {

    /** How long someone can void their own expense without an ADMIN. */
    static final Duration MARGEN_PARA_DESHACER = Duration.ofMinutes(10);
    /** Far enough for a late bill, near enough to catch a mistyped year. */
    static final int MESES_HACIA_ATRAS = 12;

    private final SalidaRepository salidaRepository;
    private final TallerRepository tallerRepository;
    private final UserRepository userRepository;
    private final TenantService tenantService;
    private final PlanFeatureService planFeatureService;
    private final BusinessCalendar calendar;

    public SalidaResponse registrar(SalidaRequest request) {
        planFeatureService.requerir(PlanFeature.SALIDAS);
        Long tallerId = tenantService.currentTallerId();
        // Serializes the workshop's expenses: a retry sees the first attempt.
        tallerRepository.findByIdForUpdate(tallerId)
                .orElseThrow(() -> new ResourceNotFoundException("Taller no encontrado con ID: " + tallerId));
        Optional<Salida> anterior = salidaRepository.findByTallerIdAndOperacionId(tallerId, request.operacionId());
        if (anterior.isPresent()) {
            return respuestaDelReintento(anterior.get(), request);
        }
        if (request.categoria().esSoloDelTitular() && !RolActual.esAdmin()) {
            throw new BadRequestException("SALIDA_SOLO_TITULAR", "Los sueldos y los retiros los registra el titular del taller.");
        }
        User usuario = usuarioActual(tallerId);
        return aRespuesta(salidaRepository.save(Salida.builder()
                .taller(tenantService.currentTallerRef())
                .operacionId(request.operacionId())
                .fecha(fechaPermitida(request.fecha()))
                .monto(request.monto())
                .metodo(request.metodo())
                .categoria(request.categoria())
                .detalle(request.detalle())
                .registradaPor(usuario)
                .registradaPorNombre(usuario.getUsername())
                .build()));
    }

    @Transactional(readOnly = true)
    public Page<SalidaResponse> listar(LocalDate desde, LocalDate hasta, CategoriaSalida categoria, Pageable pageable) {
        Periodo periodo = periodo(desde, hasta);
        Long tallerId = tenantService.currentTallerId();
        boolean admin = RolActual.esAdmin();
        LocalDate hoy = calendar.hoy();
        if (!admin && (!hoy.equals(periodo.desde()) || !hoy.equals(periodo.hasta()))) {
            throw new ForbiddenException("SALIDAS_SOLO_DEL_DIA", "Solo podés ver tus salidas de hoy.");
        }
        // The query fixes the order (latest day first); ignore any client sort.
        return salidaRepository.listar(tallerId, admin ? null : usuarioActual(tallerId).getId(),
                categoria == null ? List.of(CategoriaSalida.values()) : List.of(categoria),
                periodo.desde(), periodo.hasta(), PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()))
                .map(this::aRespuesta);
    }

    /** Salaries and withdrawals are in these totals, so they are only for an ADMIN. */
    @Transactional(readOnly = true)
    public SalidasResumen resumen(LocalDate desde, LocalDate hasta) {
        if (!RolActual.esAdmin()) {
            throw new ForbiddenException("SALIDAS_SOLO_ADMIN", "El total de salidas lo ve solo un administrador.");
        }
        Periodo periodo = periodo(desde, hasta);
        Map<MetodoPago, BigDecimal> porMetodo = enCero(MetodoPago.class);
        Map<CategoriaSalida, BigDecimal> porCategoria = enCero(CategoriaSalida.class);
        BigDecimal total = BigDecimal.ZERO;
        long cantidad = 0;
        for (SalidaRepository.Grupo grupo : salidaRepository.sumar(
                tenantService.currentTallerId(), periodo.desde(), periodo.hasta())) {
            porMetodo.merge(grupo.getMetodo(), grupo.getTotal(), BigDecimal::add);
            porCategoria.merge(grupo.getCategoria(), grupo.getTotal(), BigDecimal::add);
            total = total.add(grupo.getTotal());
            cantidad += grupo.getCantidad();
        }
        return new SalidasResumen(periodo.desde(), periodo.hasta(), total, cantidad, porMetodo, porCategoria);
    }

    @Transactional(readOnly = true)
    public SalidaResponse obtener(Long id) {
        return aRespuesta(visible(salidaRepository.findByIdAndTallerId(id, tenantService.currentTallerId()), id));
    }

    public SalidaResponse anular(Long id, String motivo) {
        planFeatureService.requerir(PlanFeature.SALIDAS);
        Long tallerId = tenantService.currentTallerId();
        Salida salida = visible(salidaRepository.findByIdAndTallerIdForUpdate(id, tallerId), id);
        if (salida.estaAnulada()) {
            throw new ConflictException("SALIDA_YA_ANULADA", "La salida ya está anulada.");
        }
        if (!puedeAnular(salida)) {
            throw new ForbiddenException("SALIDA_ANULAR_SOLO_ADMIN",
                    "Pasaron más de " + MARGEN_PARA_DESHACER.toMinutes() + " minutos. Pedile a un administrador que la anule.");
        }
        tallerRepository.findByIdForShare(tallerId);
        salida.anular(LocalDateTime.now(), usuarioActual(tallerId), motivo);
        return aRespuesta(salida);
    }

    private SalidaResponse respuestaDelReintento(Salida salida, SalidaRequest request) {
        boolean igual = salida.getMonto().compareTo(request.monto()) == 0
                && salida.getMetodo() == request.metodo()
                && salida.getCategoria() == request.categoria()
                && Objects.equals(salida.getDetalle(), request.detalle())
                // Without a day it meant "today" when it was sent, which may already be yesterday.
                && (request.fecha() == null || request.fecha().equals(salida.getFecha()));
        if (!igual) {
            throw new ConflictException("SALIDA_OPERACION_CONFLICTO",
                    "Esta salida ya se registró con otros datos. Revisala en la lista de salidas.", Map.of("salidaId", salida.getId()));
        }
        return aRespuesta(salida);
    }

    private LocalDate fechaPermitida(LocalDate pedida) {
        LocalDate hoy = calendar.hoy();
        if (pedida == null || pedida.equals(hoy)) {
            return hoy;
        }
        if (pedida.isAfter(hoy) || pedida.isBefore(hoy.minusMonths(MESES_HACIA_ATRAS))) {
            throw new BadRequestException("SALIDA_FECHA_INVALIDA",
                    "La fecha tiene que ser de hoy o de los últimos " + MESES_HACIA_ATRAS + " meses.");
        }
        if (!RolActual.esAdmin()) {
            throw new BadRequestException("SALIDA_FECHA_SOLO_HOY", "Una salida de otro día la registra un administrador.");
        }
        return pedida;
    }

    private Periodo periodo(LocalDate desde, LocalDate hasta) {
        LocalDate hoy = calendar.hoy();
        Periodo periodo = new Periodo(desde != null ? desde : hoy, hasta != null ? hasta : hoy);
        if (periodo.desde().getYear() < 1 || periodo.hasta().getYear() > 9999) {
            throw new BadRequestException("FECHA_INVALIDA", "Revisá las fechas del período.");
        }
        return periodo;
    }

    private record Periodo(LocalDate desde, LocalDate hasta) { }

    private static <E extends Enum<E>> Map<E, BigDecimal> enCero(Class<E> tipo) {
        Map<E, BigDecimal> totales = new EnumMap<>(tipo);
        for (E valor : tipo.getEnumConstants()) {
            totales.put(valor, BigDecimal.ZERO);
        }
        return totales;
    }

    /** An employee only knows their own expenses of today; anything else does not exist for them. */
    private Salida visible(Optional<Salida> encontrada, Long id) {
        return encontrada
                .filter(salida -> RolActual.esAdmin()
                        || (esDelUsuarioActual(salida) && salida.getFecha().equals(calendar.hoy())))
                .orElseThrow(() -> new ResourceNotFoundException("Salida no encontrada con ID: " + id));
    }

    private boolean puedeAnular(Salida salida) {
        return !salida.estaAnulada() && (RolActual.esAdmin() || (esDelUsuarioActual(salida)
                && salida.getCreatedAt().isAfter(LocalDateTime.now().minus(MARGEN_PARA_DESHACER))));
    }

    private SalidaResponse aRespuesta(Salida salida) {
        return new SalidaResponse(salida.getId(), salida.getFecha(), salida.getMonto(), salida.getMetodo(),
                salida.getCategoria(), salida.getDetalle(), salida.getRegistradaPorNombre(), salida.getCreatedAt(),
                salida.estaAnulada() ? SalidaResponse.Estado.ANULADA : SalidaResponse.Estado.ACTIVA,
                salida.getAnuladaAt(), salida.getAnuladaPorNombre(), salida.getMotivoAnulacion(), puedeAnular(salida));
    }

    private static boolean esDelUsuarioActual(Salida salida) {
        return salida.getRegistradaPor() != null && salida.getRegistradaPor().getId().equals(usuarioIdActual());
    }

    private static Long usuarioIdActual() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof AuthenticatedUserPrincipal principal
                ? principal.getUserId() : null;
    }

    private User usuarioActual(Long tallerId) {
        return Optional.ofNullable(usuarioIdActual())
                .flatMap(id -> userRepository.findByIdAndTallerId(id, tallerId))
                .orElseThrow(() -> new UnauthorizedException("No se pudo resolver el usuario autenticado."));
    }
}
