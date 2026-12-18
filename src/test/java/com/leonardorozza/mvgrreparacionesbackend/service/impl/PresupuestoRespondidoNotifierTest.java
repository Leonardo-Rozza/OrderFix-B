package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailSender;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PresupuestoRespondidoNotifierTest {
    private final UserRepository users = mock(UserRepository.class);
    private final EmailSender sender = mock(EmailSender.class);
    private final PresupuestoRespondidoNotifier notifier =
            new PresupuestoRespondidoNotifier(users, sender, "https://app.example.com/");
    private final PresupuestoRespondidoNotifier.Aviso aviso = new PresupuestoRespondidoNotifier.Aviso(
            7L, 21L, "ABCD2345", "Motorola G60", true, LocalDateTime.of(2026, 12, 18, 9, 5));

    @Test
    void emailsTheTitularWithTheRepairLink() {
        User titular = new User();
        titular.setEmail("titular@example.com");
        when(users.findFirstByTallerIdAndRoleAndActiveTrueOrderByIdAsc(7L, UserRole.ADMIN))
                .thenReturn(Optional.of(titular));
        notifier.notificar(aviso);
        verify(sender).enviar(eq("titular@example.com"), contains("aprobó"),
                contains("18/12 a las 09:05"), contains("https://app.example.com/reparaciones/21"));
    }

    @Test
    void sendsNothingWithoutAnActiveTitular() {
        when(users.findFirstByTallerIdAndRoleAndActiveTrueOrderByIdAsc(7L, UserRole.ADMIN)).thenReturn(Optional.empty());
        notifier.notificar(aviso);
        verifyNoInteractions(sender);
    }

    @Test
    void aDeliveryFailureNeverEscapes() {
        User titular = new User();
        titular.setEmail("titular@example.com");
        when(users.findFirstByTallerIdAndRoleAndActiveTrueOrderByIdAsc(7L, UserRole.ADMIN))
                .thenReturn(Optional.of(titular));
        doThrow(new IllegalStateException("provider down")).when(sender).enviar(any(), any(), any(), any());
        assertThatCode(() -> notifier.notificar(aviso)).doesNotThrowAnyException();
    }
}
