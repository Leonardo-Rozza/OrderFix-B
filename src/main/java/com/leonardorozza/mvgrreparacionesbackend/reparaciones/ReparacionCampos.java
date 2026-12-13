package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ForbiddenException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.FotoRequest;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.FotoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.UserSecurityStateLock;
import com.leonardorozza.mvgrreparacionesbackend.service.security.DeviceCredentialCipher;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Campos de la orden que el alta y la edición resuelven igual: técnico, credenciales cifradas y fotos.
 * No abre transacciones: corre dentro de la del servicio que lo llama.
 */
@Component
@RequiredArgsConstructor
class ReparacionCampos {

    private final UserRepository userRepository;
    private final UserSecurityStateLock userSecurityState;
    private final DeviceCredentialCipher deviceCredentialCipher;
    private final BusinessCalendar businessCalendar;

    @Value("${photos.private.enabled:false}")
    private boolean privatePhotosEnabled;

    LocalDate hoy() {
        return businessCalendar.hoy();
    }

    /** Historical assignments are preserved; only real changes require an owner and an active target. */
    User resolverTecnico(Long tecnicoId, User actual, Long tallerId) {
        if (Objects.equals(tecnicoId, actual == null ? null : actual.getId())) return actual;
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof AuthenticatedUserPrincipal principal)
                || !Objects.equals(principal.getTallerId(), tallerId)
                || principal.getAuthorities().stream().noneMatch(role -> role.getAuthority().equals("ROLE_ADMIN"))) {
            throw new ForbiddenException(
                    "TECNICO_SOLO_TITULAR", "Solo el titular puede cambiar el técnico asignado.");
        }
        if (tecnicoId == null) return null;
        User target = userRepository.findByIdAndTallerId(tecnicoId, tallerId)
                .orElseThrow(ReparacionCampos::tecnicoNoDisponible);
        // Share the deactivation lock and discard a snapshot loaded before its commit.
        userSecurityState.refreshAndLock(target);
        if (!Boolean.TRUE.equals(target.getActive()) || !Objects.equals(target.getTaller().getId(), tallerId)) {
            throw tecnicoNoDisponible();
        }
        return target;
    }

    /**
     * En alta, null significa ausencia. En actualización, null conserva el valor
     * actual para no obligar al cliente a reenviar secretos; cadena vacía lo borra.
     */
    void actualizarCredenciales(Reparacion reparacion, String patron, String pin, boolean conservarSiOmitida) {
        if (reparacion.getEstado() == EstadoReparacion.ENTREGADO) {
            reparacion.setPatronDesbloqueoCifrado(null);
            reparacion.setPinDesbloqueoCifrado(null);
            reparacion.setCredencialesCifradoVersion((short) 1);
            return;
        }
        if (!conservarSiOmitida || patron != null) {
            String pattern = normalizarCredencial(patron);
            reparacion.setPatronDesbloqueoCifrado(
                    deviceCredentialCipher.encryptPattern(pattern, reparacion.getId()));
        }
        if (!conservarSiOmitida || pin != null) {
            String pinNormalizado = normalizarCredencial(pin);
            reparacion.setPinDesbloqueoCifrado(
                    deviceCredentialCipher.encryptPin(pinNormalizado, reparacion.getId()));
        }
        reparacion.setCredencialesCifradoVersion((short) 1);
    }

    private static String normalizarCredencial(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    /** Preserve exact legacy references during edits, but never associate a new public URL. */
    void requireNoNewLegacyPhotos(List<FotoRequest> requested, List<FotoReparacion> existing) {
        if (!privatePhotosEnabled || requested == null || requested.isEmpty()) return;
        Map<FotoRequest, Integer> available = new HashMap<>();
        if (existing != null) existing.forEach(photo -> available.merge(
                new FotoRequest(photo.getUrl(), photo.getMomento() == null ? MomentoFoto.INGRESO : photo.getMomento()), 1, Integer::sum));
        for (FotoRequest photo : requested) {
            if (photo == null) throw new BadRequestException("FOTO_PRIVADA_REQUERIDA", "Las fotos nuevas requieren una carga privada.");
            FotoRequest normalized = new FotoRequest(photo.url(), photo.momento() == null ? MomentoFoto.INGRESO : photo.momento());
            int remaining = available.getOrDefault(normalized, 0);
            if (remaining < 1) throw new BadRequestException("FOTO_PRIVADA_REQUERIDA", "Las fotos nuevas requieren una carga privada.");
            available.put(normalized, remaining - 1);
        }
    }

    /** Mapea las fotos del request a entidad; momento default INGRESO si no vino. */
    List<FotoReparacion> mapFotos(List<FotoRequest> fotos) {
        if (fotos == null) {
            return List.of();
        }
        return fotos.stream()
                .map(f -> FotoReparacion.builder()
                        .url(f.url())
                        .momento(f.momento() != null ? f.momento() : MomentoFoto.INGRESO)
                        .build())
                .toList();
    }

    private static ResourceNotFoundException tecnicoNoDisponible() {
        return new ResourceNotFoundException("TECNICO_NO_DISPONIBLE", "Técnico no disponible.");
    }
}
