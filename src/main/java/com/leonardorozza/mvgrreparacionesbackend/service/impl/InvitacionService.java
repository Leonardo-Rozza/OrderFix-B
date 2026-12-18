package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.AuthToken;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoAuthToken;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.AuthTokenRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;

/**
 * Employees join by email invitation: the ADMIN creates the (pending) row, the employee opens a
 * single-use link and chooses their own password, which also confirms the email.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class InvitacionService {

    public static final String CODE_INVALID = "INVITACION_INVALIDA";
    private static final String MESSAGE_INVALID = "La invitación no es válida o ya venció. Pedile al titular que te la envíe de nuevo.";

    private final UserRepository userRepository;
    private final AuthTokenRepository authTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final UserSecurityStateLock securityState;
    private final AccountInvitationNotifier notifier;

    /** Sends (or re-sends) the invitation once the caller's transaction has committed. */
    public void enviar(User user) {
        Long userId = user == null ? null : user.getId();
        Long tallerId = user == null || user.getTaller() == null ? null : user.getTaller().getId();
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            notifier.notifyInvitation(userId, tallerId);
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            log.warn("Invitación omitida: COMMIT_CALLBACK_UNAVAILABLE.");
            return;
        }
        // Capture only durable ids, never a managed User.
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { notifier.notifyInvitation(userId, tallerId); }
        });
    }

    @Transactional
    public void aceptar(String token, String nuevaPassword) {
        AuthToken authToken = authTokenRepository
                .findByTokenHashAndTipo(AccountEmailTokenIssue.sha256(token), TipoAuthToken.INVITACION)
                .filter(AuthToken::isUsable)
                .orElseThrow(InvitacionService::invalid);
        User user = authToken.getUser();
        securityState.refreshAndLock(user);
        // A concurrent request may have consumed or replaced this token while we waited for the lock.
        try { securityState.refreshToken(authToken); }
        catch (EntityNotFoundException replaced) { throw invalid(); }
        if (!authToken.isUsable() || !Boolean.TRUE.equals(user.getActive())
                || Boolean.TRUE.equals(user.getEmailVerificado())
                || user.getTaller() == null || !Boolean.TRUE.equals(user.getTaller().getActivo())) {
            throw invalid();
        }
        user.cambiarPassword(passwordEncoder.encode(nuevaPassword));
        user.setEmailVerificado(true);
        userRepository.save(user);
        authToken.setUsadoEn(LocalDateTime.now());
        authTokenRepository.save(authToken);
        log.info("Invitación aceptada por el usuario {}", user.getId());
    }

    private static BadRequestException invalid() {
        return new BadRequestException(CODE_INVALID, MESSAGE_INVALID);
    }
}
