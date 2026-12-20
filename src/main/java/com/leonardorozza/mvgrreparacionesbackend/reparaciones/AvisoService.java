package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.AvisoPendienteResponse;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.AvisoRegistradoResponse;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.AvisoResponse;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionAviso;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionAvisoRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

import static com.leonardorozza.mvgrreparacionesbackend.reparaciones.ReparacionErrores.reparacionNoEncontrada;

/**
 * Customer notices: who still has to be told, recording that the workshop did it, and the undo. The app opens
 * WhatsApp but cannot know the message was sent, so a notice means "the employee said they told the customer".
 * Every employee can use it; nothing here carries money.
 */
@Service
@RequiredArgsConstructor
public class AvisoService {

    /** Same cap as every other list. */
    static final int TAMANO_MAXIMO = 100;
    private static final int NOMBRE_MAXIMO = 50;

    private final ReparacionRepository reparacionRepository;
    private final ReparacionAvisoRepository avisoRepository;
    private final UserRepository userRepository;
    private final TenantService tenantService;
    private final BusinessCalendar businessCalendar;
    private final WhatsappLinks whatsappLinks;

    /** The customers to notify, oldest wait first; one query for the page and one for its total. */
    @Transactional(readOnly = true)
    public Page<AvisoPendienteResponse> pendientes(Pageable pageable) {
        Pageable pagina = PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), TAMANO_MAXIMO));
        return reparacionRepository.avisosPendientes(tenantService.currentTallerId(),
                        AvisoReglas.ESPERANDO_CLIENTE, AvisoReglas.LISTOS, AvisoReglas.corteRecordatorio(businessCalendar), pagina)
                .map(AvisoService::pendiente);
    }

    /** The total of {@link #pendientes}: Inicio shows this number, so it is computed by the same definition. */
    @Transactional(readOnly = true)
    public long contarPendientes() {
        return reparacionRepository.contarAvisosPendientes(tenantService.currentTallerId(),
                AvisoReglas.ESPERANDO_CLIENTE, AvisoReglas.LISTOS, AvisoReglas.corteRecordatorio(businessCalendar));
    }

    /**
     * Records the notice and builds the message in one step, under the order's lock, so both speak about the same
     * state. Allowed in any state (the button works on closed orders too); only the four waiting states list.
     */
    @Transactional
    public AvisoRegistradoResponse registrar(Long reparacionId, CanalAviso canal) {
        if (canal == null || !canal.registrableDesdeCliente()) {
            throw new BadRequestException("CANAL_AVISO_INVALIDO",
                    "Ese canal no se puede registrar a mano: usá WHATSAPP o MANUAL.");
        }
        Long tallerId = tenantService.currentTallerId();
        Reparacion r = reparacionRepository.findByIdAndTallerIdForUpdate(reparacionId, tallerId)
                .orElseThrow(() -> reparacionNoEncontrada(reparacionId));

        // Same rule as RECORDAR_RETIRO in the list: told about this state, and seven days went by.
        LocalDateTime corte = AvisoReglas.corteRecordatorio(businessCalendar);
        boolean recordatorio = AvisoReglas.LISTOS.contains(r.getEstado())
                && ultimoAviso(r).filter(ultimo -> !ultimo.getCreatedAt().isAfter(corte)).isPresent();
        var whatsapp = canal == CanalAviso.WHATSAPP ? whatsappLinks.armar(r, recordatorio) : null;
        if (whatsapp != null && whatsapp.telefono().isEmpty()) {
            throw new ConflictException("CLIENTE_SIN_TELEFONO",
                    "El cliente no tiene un teléfono cargado. Cargalo o marcá que ya le avisaste.");
        }

        User usuario = usuarioActual();
        ReparacionAviso guardado = avisoRepository.save(ReparacionAviso.builder()
                .tallerId(tallerId)
                .reparacionId(r.getId())
                .estado(r.getEstado())
                .canal(canal)
                .usuarioId(usuario != null ? usuario.getId() : null)
                .usuarioNombre(nombre(usuario))
                .createdAt(LocalDateTime.now())
                .build());
        return new AvisoRegistradoResponse(responder(guardado), whatsapp);
    }

    /** Takes a WHATSAPP or MANUAL notice back (the message may never have been sent). The email one stays. */
    @Transactional
    public void deshacer(Long reparacionId, Long avisoId) {
        Long tallerId = tenantService.currentTallerId();
        reparacionRepository.findByIdAndTallerIdForUpdate(reparacionId, tallerId)
                .orElseThrow(() -> reparacionNoEncontrada(reparacionId));
        ReparacionAviso aviso = avisoRepository.findByIdAndReparacionIdAndTallerId(avisoId, reparacionId, tallerId)
                .orElseThrow(() -> new ResourceNotFoundException("AVISO_NO_ENCONTRADO",
                        "Aviso no encontrado con ID: " + avisoId));
        if (!aviso.getCanal().registrableDesdeCliente()) {
            throw new ConflictException("AVISO_NO_REVERSIBLE",
                    "Ese aviso lo mandó el sistema por email y no se puede deshacer.");
        }
        avisoRepository.delete(aviso);
    }

    /** The last notice of the order since it entered its current state, for the detail screen. */
    @Transactional(readOnly = true)
    public AvisoResponse ultimoAvisoDe(Reparacion r) {
        return ultimoAviso(r).map(AvisoService::responder).orElse(null);
    }

    private Optional<ReparacionAviso> ultimoAviso(Reparacion r) {
        return avisoRepository
                .findFirstByReparacionIdAndTallerIdAndEstadoAndCreatedAtGreaterThanEqualOrderByCreatedAtDescIdDesc(
                        r.getId(), r.getTaller().getId(), r.getEstado(), r.getEstadoDesde());
    }

    private static AvisoPendienteResponse pendiente(Object[] fila) {
        LocalDateTime ultimo = (LocalDateTime) fila[9];
        return new AvisoPendienteResponse(
                (Long) fila[0],
                (String) fila[1],
                unir((String) fila[2], (String) fila[3]),
                telefonoUtil((String) fila[4]),
                unir((String) fila[5], (String) fila[6]),
                (EstadoReparacion) fila[7],
                ultimo == null ? MotivoAviso.SIN_AVISAR : MotivoAviso.RECORDAR_RETIRO,
                (LocalDateTime) fila[8],
                ultimo);
    }

    private static AvisoResponse responder(ReparacionAviso a) {
        return new AvisoResponse(a.getId(), a.getEstado(), a.getCanal(), a.getCreatedAt(), a.getUsuarioNombre());
    }

    /** What the customer left, or null when no digit is there for WhatsApp to use. */
    private static String telefonoUtil(String telefono) {
        return telefono == null || WhatsappLinks.telefono(telefono).isEmpty() ? null : telefono.trim();
    }

    private static String unir(String a, String b) {
        String unido = ((a == null ? "" : a.trim()) + " " + (b == null ? "" : b.trim())).trim();
        return unido.isEmpty() ? null : unido;
    }

    private static String nombre(User usuario) {
        if (usuario == null || usuario.getUsername() == null) {
            return null;
        }
        String nombre = usuario.getUsername();
        return nombre.length() > NOMBRE_MAXIMO ? nombre.substring(0, NOMBRE_MAXIMO) : nombre;
    }

    /** The authenticated user, or null when there is no human behind the call. */
    private User usuarioActual() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUserPrincipal principal) {
            return userRepository.findById(principal.getUserId()).orElse(null);
        }
        return null;
    }
}
