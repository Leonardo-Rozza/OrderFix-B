package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.UnauthorizedException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.AuthResponseDto;
import com.leonardorozza.mvgrreparacionesbackend.shared.PasswordBytes;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;

/**
 * Password change for a signed-in user. A wrong current password is a 400 with its own code, never a
 * 401: the frontend treats 401 as "session over" and would sign the user out for a typo.
 */
@Service
public class CambioPasswordService {

    public static final String CODE_WRONG_CURRENT = "PASSWORD_ACTUAL_INCORRECTA";
    /** The account signs in with Google and has no password to change: it creates one with "Olvidé mi contraseña". */
    public static final String CODE_NO_PASSWORD = "SIN_PASSWORD";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final UserSecurityStateLock securityState;
    private final AccountSessionPolicy sessionPolicy;
    private final TransactionTemplate transaction;

    public CambioPasswordService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                                 UserSecurityStateLock securityState, AccountSessionPolicy sessionPolicy,
                                 PlatformTransactionManager transactionManager) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.securityState = securityState;
        this.sessionPolicy = sessionPolicy;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** Not transactional: the change commits first, then the fresh session is read from committed state. */
    public AuthResponseDto cambiar(AuthenticatedUserPrincipal principal, String passwordActual, String nuevaPassword) {
        transaction.executeWithoutResult(status -> aplicar(principal, passwordActual, nuevaPassword));
        return sessionPolicy.issueSession(principal.getUserId(), principal.getTallerId(), nuevaPassword);
    }

    private void aplicar(AuthenticatedUserPrincipal principal, String passwordActual, String nuevaPassword) {
        if (principal == null || principal.getUserId() == null || principal.getTallerId() == null) {
            throw new UnauthorizedException("No hay un usuario autenticado asociado a la petición.");
        }
        User user = userRepository.findByIdAndTallerId(principal.getUserId(), principal.getTallerId())
                .orElseThrow(() -> new UnauthorizedException("El usuario autenticado ya no está disponible."));
        securityState.refreshAndLock(user);
        if (user.getTokenVersion() != principal.getTokenVersion()) {
            throw new UnauthorizedException("El usuario autenticado ya no está disponible.");
        }
        if (!user.tienePassword()) {
            throw new BadRequestException(CODE_NO_PASSWORD,
                    "Tu cuenta entra con Google y todavía no tiene contraseña. Para crear una, usá \"Olvidé mi contraseña\" en la pantalla de ingreso.");
        }
        // BCrypt cannot even compare more than 72 bytes: such a value is simply not the current password.
        if (passwordActual.getBytes(StandardCharsets.UTF_8).length > PasswordBytes.MAX_BYTES
                || !passwordEncoder.matches(passwordActual, user.getPassword())) {
            throw new BadRequestException(CODE_WRONG_CURRENT, "La contraseña actual no es correcta.");
        }
        user.cambiarPassword(passwordEncoder.encode(nuevaPassword));
        userRepository.save(user);
    }
}
