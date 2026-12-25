package com.leonardorozza.mvgrreparacionesbackend.arqueos;

import com.leonardorozza.mvgrreparacionesbackend.arqueos.http.*;
import com.leonardorozza.mvgrreparacionesbackend.arqueos.persistence.Arqueo;
import com.leonardorozza.mvgrreparacionesbackend.arqueos.persistence.ArqueoRepository;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.config.security.RolActual;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.*;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanFeature;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.TallerRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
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
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The cash of the drawer: how much there should be since the last count and how much there is.
 *
 * <p>A count takes the workshop row for update and only then reads the clock. Whoever registers or voids a movement holds
 * that row (shared or for update) before reading theirs, so each movement falls in exactly one period.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class ArqueoService {

    /** How long someone can void their own count without an ADMIN. */
    static final Duration MARGEN_PARA_DESHACER = Duration.ofMinutes(10);
    private static final LocalDateTime SIEMPRE = LocalDate.EPOCH.atStartOfDay();

    private final ArqueoRepository arqueoRepository;
    private final TallerRepository tallerRepository;
    private final UserRepository userRepository;
    private final TenantService tenantService;
    private final PlanFeatureService planFeatureService;
    private final BusinessCalendar calendar;

    @Transactional(readOnly = true)
    public CajaActual actual() {
        Long tallerId = tenantService.currentTallerId();
        Optional<Arqueo> ultimo = ultimo(tallerId);
        if (ultimo.isEmpty()) {
            return CajaActual.sinIniciar();
        }
        Arqueo anterior = ultimo.get();
        if (!RolActual.esAdmin()) {
            return new CajaActual(true, anterior.getHasta(), anterior.getRegistradoPorNombre(), anterior.getDejado(),
                    null, null, null, null, null);
        }
        LocalDateTime ahora = ahora();
        Efectivo efectivo = efectivo(tallerId, anterior, ahora);
        return new CajaActual(true, anterior.getHasta(), anterior.getRegistradoPorNombre(), anterior.getDejado(),
                efectivo.cobros(), efectivo.salidas(), efectivo.anulaciones(), efectivo.esperado(),
                arqueoRepository.salidasDeAntes(tallerId, anterior.getHasta(), ahora, calendar.diaDe(anterior.getHasta())));
    }

    @Transactional(readOnly = true)
    public Page<ArqueoResponse> listar(Pageable pageable) {
        Long tallerId = tenantService.currentTallerId();
        boolean admin = RolActual.esAdmin();
        Long ultimoId = ultimo(tallerId).map(Arqueo::getId).orElse(null);
        // The query fixes the order (newest first); ignore any client sort.
        return arqueoRepository.listar(tallerId, admin ? null : usuarioActual(tallerId).getId(),
                        admin ? SIEMPRE : calendar.inicioDelDia(calendar.hoy()),
                        PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()))
                .map(arqueo -> aRespuesta(arqueo, ultimoId));
    }

    public ArqueoResponse empezar(ArqueoInicioRequest request) {
        planFeatureService.requerir(PlanFeature.ARQUEOS);
        if (!RolActual.esAdmin()) {
            throw new ForbiddenException("ARQUEO_INICIO_SOLO_ADMIN", "El cierre de caja lo empieza un administrador.");
        }
        Long tallerId = bloquearTaller();
        Optional<Arqueo> repetido = arqueoRepository.findByTallerIdAndOperacionId(tallerId, request.operacionId());
        if (repetido.isPresent()) {
            return respuestaDelReintento(repetido.get(), Arqueo.Tipo.INICIO, request.contado(), request.contado(), null);
        }
        return guardar(tallerId, Arqueo.builder().tipo(Arqueo.Tipo.INICIO).operacionId(request.operacionId())
                .hasta(ahora()).contado(request.contado()).dejado(request.contado()));
    }

    public ArqueoResponse cerrar(ArqueoRequest request) {
        planFeatureService.requerir(PlanFeature.ARQUEOS);
        Long tallerId = bloquearTaller();
        Optional<Arqueo> repetido = arqueoRepository.findByTallerIdAndOperacionId(tallerId, request.operacionId());
        if (repetido.isPresent()) {
            return respuestaDelReintento(
                    repetido.get(), Arqueo.Tipo.CIERRE, request.contado(), request.loQueQueda(), request.nota());
        }
        if (request.loQueQueda().compareTo(request.contado()) > 0) {
            throw new BadRequestException("ARQUEO_DEJADO_INVALIDO", "No puede quedar en la caja más de lo que contaste.");
        }
        Arqueo anterior = ultimo(tallerId).orElseThrow(() -> new ConflictException("ARQUEO_SIN_INICIAR",
                "Todavía no se empezó a usar el cierre de caja. Lo empieza un administrador."));
        LocalDateTime ahora = ahora();
        Efectivo efectivo = efectivo(tallerId, anterior, ahora);
        // An employee does not see the expected amount, so a guess of theirs is not answered either.
        if (RolActual.esAdmin() && request.esperado() != null && request.esperado().compareTo(efectivo.esperado()) != 0) {
            throw new ConflictException("ARQUEO_CAMBIO",
                    "Hubo un movimiento de efectivo mientras contabas. Revisá el total y volvé a confirmar.");
        }
        return guardar(tallerId, Arqueo.builder().tipo(Arqueo.Tipo.CIERRE).operacionId(request.operacionId())
                .desde(anterior.getHasta()).hasta(ahora)
                .inicial(efectivo.inicial()).cobros(efectivo.cobros()).salidas(efectivo.salidas())
                .anulaciones(efectivo.anulaciones()).esperado(efectivo.esperado())
                .contado(request.contado()).dejado(request.loQueQueda()).nota(request.nota()));
    }

    public ArqueoResponse anular(Long id, String motivo) {
        planFeatureService.requerir(PlanFeature.ARQUEOS);
        Long tallerId = bloquearTaller();
        Arqueo arqueo = arqueoRepository.findByIdAndTallerId(id, tallerId)
                .filter(encontrado -> RolActual.esAdmin() || (esDelUsuarioActual(encontrado)
                        && !encontrado.getHasta().isBefore(calendar.inicioDelDia(calendar.hoy()))))
                .orElseThrow(() -> new ResourceNotFoundException("Cierre de caja no encontrado con ID: " + id));
        if (arqueo.estaAnulado()) {
            throw new ConflictException("ARQUEO_YA_ANULADO", "El cierre ya está anulado.");
        }
        Long ultimoId = ultimo(tallerId).map(Arqueo::getId).orElse(null);
        if (!arqueo.getId().equals(ultimoId)) {
            throw new ConflictException("ARQUEO_NO_ES_EL_ULTIMO",
                    "Solo se puede anular el último cierre, porque los siguientes empiezan con lo que quedó en este.");
        }
        if (!puedeAnular(arqueo, ultimoId)) {
            throw new ForbiddenException("ARQUEO_ANULAR_SOLO_ADMIN",
                    "Pasaron más de " + MARGEN_PARA_DESHACER.toMinutes() + " minutos. Pedile a un administrador que lo anule.");
        }
        arqueo.anular(LocalDateTime.now(), usuarioActual(tallerId), motivo);
        return aRespuesta(arqueo, null);
    }

    private record Efectivo(BigDecimal inicial, BigDecimal cobros, BigDecimal salidas, BigDecimal anulaciones) {
        BigDecimal esperado() {
            return inicial.add(cobros).subtract(salidas).add(anulaciones);
        }
    }

    private Efectivo efectivo(Long tallerId, Arqueo anterior, LocalDateTime hasta) {
        LocalDateTime desde = anterior.getHasta();
        return new Efectivo(anterior.getDejado(),
                arqueoRepository.cobros(tallerId, desde, hasta),
                arqueoRepository.salidas(tallerId, desde, hasta, calendar.diaDe(desde)),
                arqueoRepository.salidasDeAntesAnuladas(tallerId, desde, hasta)
                        .subtract(arqueoRepository.cobrosDeAntesAnulados(tallerId, desde, hasta)));
    }

    /** Waits for the movements that are being saved, and makes the next ones wait. */
    private Long bloquearTaller() {
        Long tallerId = tenantService.currentTallerId();
        tallerRepository.findByIdForUpdate(tallerId)
                .orElseThrow(() -> new ResourceNotFoundException("Taller no encontrado con ID: " + tallerId));
        return tallerId;
    }

    private Optional<Arqueo> ultimo(Long tallerId) {
        return arqueoRepository.findFirstByTallerIdAndAnuladoAtIsNullOrderByHastaDescIdDesc(tallerId);
    }

    /** Same clock as the created_at of the movements, with the precision the database keeps. */
    private static LocalDateTime ahora() {
        return LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }

    private ArqueoResponse guardar(Long tallerId, Arqueo.ArqueoBuilder datos) {
        User usuario = usuarioActual(tallerId);
        Arqueo arqueo = arqueoRepository.save(datos.taller(tenantService.currentTallerRef())
                .registradoPor(usuario).registradoPorNombre(usuario.getUsername()).build());
        return aRespuesta(arqueo, arqueo.getId());
    }

    private ArqueoResponse respuestaDelReintento(
            Arqueo arqueo, Arqueo.Tipo tipo, BigDecimal contado, BigDecimal dejado, String nota) {
        boolean igual = arqueo.getTipo() == tipo
                && arqueo.getContado().compareTo(contado) == 0
                && arqueo.getDejado().compareTo(dejado) == 0
                && Objects.equals(arqueo.getNota(), nota);
        if (!igual) {
            throw new ConflictException("ARQUEO_OPERACION_CONFLICTO",
                    "Este cierre ya se registró con otros datos. Revisalo en el historial.", Map.of("arqueoId", arqueo.getId()));
        }
        return aRespuesta(arqueo, ultimo(arqueo.getTaller().getId()).map(Arqueo::getId).orElse(null));
    }

    private boolean puedeAnular(Arqueo arqueo, Long ultimoId) {
        return arqueo.getId().equals(ultimoId) && (RolActual.esAdmin() || (esDelUsuarioActual(arqueo)
                && arqueo.getHasta().isAfter(LocalDateTime.now().minus(MARGEN_PARA_DESHACER))));
    }

    private ArqueoResponse aRespuesta(Arqueo arqueo, Long ultimoId) {
        boolean admin = RolActual.esAdmin();
        return new ArqueoResponse(arqueo.getId(), arqueo.getTipo(), arqueo.getDesde(), arqueo.getHasta(), arqueo.getInicial(),
                admin ? arqueo.getCobros() : null, admin ? arqueo.getSalidas() : null, admin ? arqueo.getAnulaciones() : null,
                admin ? arqueo.getEsperado() : null, arqueo.getContado(), admin ? arqueo.diferencia() : null,
                arqueo.getDejado(), arqueo.getNota(), arqueo.getRegistradoPorNombre(),
                arqueo.estaAnulado() ? ArqueoResponse.Estado.ANULADO : ArqueoResponse.Estado.ACTIVO,
                arqueo.getAnuladoAt(), arqueo.getAnuladoPorNombre(), arqueo.getMotivoAnulacion(), puedeAnular(arqueo, ultimoId));
    }

    private static boolean esDelUsuarioActual(Arqueo arqueo) {
        return arqueo.getRegistradoPor() != null && arqueo.getRegistradoPor().getId().equals(usuarioIdActual());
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
