package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.PlanLimitException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoAuthToken;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.AuthTokenRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.usuario.ActualizarUsuarioRequestDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.usuario.CrearUsuarioRequestDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.usuario.UsuarioResponseDTO;
import com.leonardorozza.mvgrreparacionesbackend.shared.EmailNormalizer;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Gestión de empleados (usuarios) del taller. Solo accesible por el ADMIN
 * titular. Los empleados siempre son USER y su rol no se puede promover.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class UsuarioService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final TenantService tenantService;
    private final PlanFeatureService planFeatureService;
    private final UserSecurityStateLock securityState;
    private final CuentaService cuentaService;
    private final InvitacionService invitacionService;
    private final AuthTokenRepository authTokenRepository;

    public UsuarioResponseDTO crear(CrearUsuarioRequestDTO request) {
        validarRolDeEmpleado(request.getRole());
        Long tallerId = tenantService.currentTallerId();
        // FREE permite 1 usuario (el dueño). Para sumar empleados hay que ser PRO.
        if (!planFeatureService.esPro(tallerId) && userRepository.countByTallerId(tallerId) >= 1) {
            throw new PlanLimitException(
                    "EMPLEADOS_PLAN_FREE",
                    "El plan gratis es para un solo usuario. Pasá a PRO para agregar empleados.");
        }
        String email = EmailNormalizer.normalize(request.getEmail());
        if (userRepository.existsByEmail(email)) {
            throw new BadRequestException("EMAIL_EN_USO", "Ya existe una cuenta con ese email.");
        }

        // Without a password the employee is invited and chooses their own; the stored hash is of a
        // random value nobody knows, so the pending row cannot sign in until the invitation is accepted.
        boolean invitar = request.getPassword() == null || request.getPassword().isBlank();
        User user = User.builder()
                .username(request.getUsername().trim())
                .email(email)
                .password(passwordEncoder.encode(invitar ? contrasenaInutilizable() : request.getPassword()))
                .role(UserRole.USER)
                .active(true)
                .emailVerificado(false)
                .taller(tenantService.currentTallerRef())
                .build();

        User saved = userRepository.save(user);
        // Reuse the registration flow: issue and deliver only after this employee commits.
        if (invitar) {
            invitacionService.enviar(saved);
        } else {
            cuentaService.enviarVerificacion(saved);
        }
        return toDTO(saved);
    }

    /** Sends the invitation again (ADMIN, same workshop, pending and active employees only). */
    public void reenviarInvitacion(Long id) {
        User user = userRepository.findByIdAndTallerId(id, tenantService.currentTallerId())
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado con ID: " + id));
        securityState.refreshAndLock(user);
        exigirPendiente(user, "USUARIO_NO_PENDIENTE");
        if (!Boolean.TRUE.equals(user.getActive())) {
            throw new BadRequestException("USUARIO_INACTIVO",
                    "Activá al empleado antes de reenviarle la invitación.");
        }
        // The issuer replaces any earlier invitation token of this user.
        invitacionService.enviar(user);
    }

    @Transactional(readOnly = true)
    public List<UsuarioResponseDTO> listar() {
        return userRepository.findAllByTallerId(tenantService.currentTallerId())
                .stream()
                .map(this::toDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public UsuarioResponseDTO obtener(Long id) {
        return userRepository.findByIdAndTallerId(id, tenantService.currentTallerId())
                .map(this::toDTO)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado con ID: " + id));
    }

    public UsuarioResponseDTO actualizar(Long id, ActualizarUsuarioRequestDTO request) {
        User user = userRepository.findByIdAndTallerId(id, tenantService.currentTallerId())
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado con ID: " + id));

        // A request may have loaded this entity before a concurrent personal exit committed.
        securityState.refreshAndLock(user);

        // El rol refleja titular vs empleado y no es una preferencia editable.
        if (request.getRole() != null && request.getRole() != user.getRole()) {
            throw new BadRequestException(
                    "ROL_USUARIO_INMUTABLE",
                    "El rol de un usuario no se puede cambiar desde la gestión de empleados.",
                    Map.of(
                            "rolActual", user.getRole().name(),
                            "rolSolicitado", request.getRole().name()));
        }

        // Evita que el titular se bloquee a sí mismo.
        boolean esMiPropiaCuenta = user.getId().equals(usuarioIdActual());
        if (esMiPropiaCuenta && Boolean.FALSE.equals(request.getActive())) {
            throw new BadRequestException("No podés desactivar tu propia cuenta.");
        }

        if (request.getUsername() != null) {
            user.setUsername(request.getUsername().trim());
        }

        boolean emailCorregido = false;
        if (request.getEmail() != null && !request.getEmail().equals(user.getEmail())) {
            if (esMiPropiaCuenta) {
                throw new BadRequestException("EMAIL_NO_EDITABLE", "No podés cambiar el email de tu propia cuenta.");
            }
            exigirPendiente(user, "EMAIL_NO_EDITABLE");
            if (userRepository.existsByEmail(request.getEmail())) {
                throw new BadRequestException("EMAIL_EN_USO", "Ya existe una cuenta con ese email.");
            }
            user.setEmail(request.getEmail());
            authTokenRepository.deleteByUserIdAndTipo(user.getId(), TipoAuthToken.INVITACION);
            authTokenRepository.deleteByUserIdAndTipo(user.getId(), TipoAuthToken.VERIFICACION_EMAIL);
            emailCorregido = true;
        }

        if (request.getActive() != null) {
            // Ending access also ends sessions: a later reactivation must not revive an old token.
            if (Boolean.TRUE.equals(user.getActive()) && !request.getActive()) {
                user.setTokenVersion(Math.addExact(user.getTokenVersion(), 1L));
            }
            user.setActive(request.getActive());
        }

        User saved = userRepository.save(user);
        if (emailCorregido && Boolean.TRUE.equals(saved.getActive())) {
            invitacionService.enviar(saved);
        }
        return toDTO(saved);
    }

    /** Only an employee who has not confirmed their email yet can be re-invited or have the email fixed. */
    private void exigirPendiente(User user, String codigo) {
        if (Boolean.TRUE.equals(user.getEmailVerificado())) {
            throw new BadRequestException(codigo,
                    "El empleado ya confirmó su email: la invitación y el cambio de email no aplican.");
        }
    }

    private static String contrasenaInutilizable() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private void validarRolDeEmpleado(UserRole roleSolicitado) {
        if (roleSolicitado == null || roleSolicitado == UserRole.USER) {
            return;
        }
        throw new BadRequestException(
                "EMPLEADO_DEBE_SER_USER",
                "Los empleados se crean con rol USER; el ADMIN titular es único por taller.",
                Map.of(
                        "rolPermitido", UserRole.USER.name(),
                        "rolSolicitado", roleSolicitado.name()));
    }

    private Long usuarioIdActual() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthenticatedUserPrincipal principal) {
            return principal.getUserId();
        }
        return null;
    }

    private UsuarioResponseDTO toDTO(User u) {
        return new UsuarioResponseDTO(
                u.getId(), u.getUsername(), u.getEmail(), u.getRole(), Boolean.TRUE.equals(u.getActive()),
                Boolean.TRUE.equals(u.getEmailVerificado()));
    }
}
