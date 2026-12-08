package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.persistence.projection.AccountSessionSnapshot;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoAuthToken;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.AuthTokenRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import org.junit.jupiter.api.Test;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Optional;
import static org.mockito.ArgumentMatchers.*;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryGuard;
import org.springframework.transaction.PlatformTransactionManager;
import static org.mockito.Mockito.*;

class AccountTokenAdmissionTest {
    @Test void aRepeatedRecipientMustNotInvalidateItsPreviousVerificationLink() {
        var users = mock(UserRepository.class);
        var tokens = mock(AuthTokenRepository.class);
        var workshop = Taller.builder().id(19L).activo(true).build();
        var user = User.builder().id(7L).email("owner@example.test").username("Owner")
                .active(true).emailVerificado(false).taller(workshop).build();
        when(users.findSessionSnapshotByIdAndTallerId(7L, 19L)).thenReturn(Optional.of(AccountSessionSnapshot.fromUser(user)));
        var guard = mock(EmailDeliveryGuard.class);
        when(guard.reserve(anyString(), any())).thenReturn(
                new EmailDeliveryGuard.Admission(EmailDeliveryGuard.Reason.ADMITTED, mock(EmailDeliveryGuard.Permit.class)),
                new EmailDeliveryGuard.Admission(EmailDeliveryGuard.Reason.COOLDOWN, null));
        var issuer = new AccountVerificationTokenIssuer(users, tokens, 48, new SecureRandom(), LocalDateTime::now,
                guard, mock(PlatformTransactionManager.class));
        issuer.issue(7L, 19L);
        issuer.issue(7L, 19L);
        verify(tokens, times(1)).deleteByUserIdAndTipo(7L, TipoAuthToken.VERIFICACION_EMAIL);
    }
}
