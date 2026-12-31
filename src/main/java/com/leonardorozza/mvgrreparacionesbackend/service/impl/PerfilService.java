package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureAccess;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.UnauthorizedException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.TallerRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.photos.PrivatePhotoService;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.perfil.PerfilResponseDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.perfil.PerfilTallerDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.perfil.PerfilUsuarioDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class PerfilService {

    private final UserRepository userRepository;
    private final TallerRepository tallerRepository;
    private final TenantService tenantService;
    private final Clock clock;
    private final ObjectProvider<PrivatePhotoService> photoServices;

    @Transactional(readOnly = true)
    public PerfilResponseDTO obtener(AuthenticatedUserPrincipal principal) {
        return toResponse(cargar(principal));
    }

    /** Cualquier usuario edita su propio nombre visible; email y rol quedan fuera. */
    @Transactional
    public PerfilResponseDTO actualizarNombre(AuthenticatedUserPrincipal principal, String username) {
        User user = cargar(principal);
        user.setUsername(username.trim());
        return toResponse(userRepository.save(user));
    }

    /** Only the owner (enforced at the controller) renames the workshop. */
    @Transactional
    public PerfilResponseDTO actualizarNombreTaller(AuthenticatedUserPrincipal principal, String nombre) {
        User user = cargarParaEditarTaller(principal);
        user.getTaller().setNombre(nombre);
        return toResponse(userRepository.save(user));
    }

    /** Only the owner (enforced at the controller) edits the workshop phone shown on the tracking page. */
    @Transactional
    public PerfilResponseDTO actualizarTelefonoTaller(AuthenticatedUserPrincipal principal, String telefono) {
        User user = cargarParaEditarTaller(principal);
        user.getTaller().setTelefono(telefono);
        return toResponse(userRepository.save(user));
    }

    /**
     * Saving a workshop writes its whole row, the order counter included. The lock goes before the first read, so an
     * order created at the same time keeps its number and the next one does not repeat it.
     */
    private User cargarParaEditarTaller(AuthenticatedUserPrincipal principal) {
        tallerRepository.findByIdForUpdate(tenantService.currentTallerIdForAccount());
        return cargar(principal);
    }

    private User cargar(AuthenticatedUserPrincipal principal) {
        if (principal == null || principal.getUserId() == null || principal.getTallerId() == null) {
            throw new UnauthorizedException("No hay un usuario autenticado asociado a la petición.");
        }

        Long tallerId = tenantService.currentTallerIdForAccount();
        if (!Objects.equals(principal.getTallerId(), tallerId)) {
            throw new UnauthorizedException("La identidad autenticada no corresponde al taller actual.");
        }

        User user = userRepository.findPerfilByIdAndTallerId(principal.getUserId(), tallerId)
                .orElseThrow(() -> new UnauthorizedException("El usuario autenticado ya no está disponible."));
        if (user.getTokenVersion() != principal.getTokenVersion()
                || WorkshopClosureAccess.mode(user, clock.instant()) == WorkshopClosureAccess.Mode.DENIED) {
            throw new UnauthorizedException("El usuario autenticado ya no está disponible.");
        }
        return user;
    }

    private PerfilResponseDTO toResponse(User user) {
        var accessMode = WorkshopClosureAccess.mode(user, clock.instant());
        Taller taller = user.getTaller();
        return new PerfilResponseDTO(
                new PerfilUsuarioDTO(user.getId(), user.getUsername(), user.getEmail(), user.getRole(),
                        Boolean.TRUE.equals(user.getEmailVerificado()), user.tienePassword()),
                new PerfilTallerDTO(taller.getId(), taller.getNombre(), taller.getTelefono(),
                        taller.isEmpleadosVenCajaDelDia()),
                accessMode,
                photoServices.getIfAvailable() != null
        );
    }
}
