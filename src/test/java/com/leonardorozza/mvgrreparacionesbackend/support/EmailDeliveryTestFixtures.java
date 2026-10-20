package com.leonardorozza.mvgrreparacionesbackend.support;

import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryGuard;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Explicit admission doubles for existing adapter tests; never registered by application code. */
public final class EmailDeliveryTestFixtures {
    private EmailDeliveryTestFixtures() { }

    public static PlatformTransactionManager transactionManager() {
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenAnswer(ignored -> new SimpleTransactionStatus());
        return manager;
    }

    public static EmailDeliveryGuard admitting() {
        EmailDeliveryGuard guard = mock(EmailDeliveryGuard.class);
        when(guard.reserve(anyString(), any(EmailDeliveryGuard.Channel.class))).thenAnswer(ignored ->
                new EmailDeliveryGuard.Admission(EmailDeliveryGuard.Reason.ADMITTED,
                        mock(EmailDeliveryGuard.Permit.class)));
        when(guard.consume(any(EmailDeliveryGuard.Permit.class), anyString())).thenReturn(true);
        return guard;
    }

    public static EmailDeliveryGuard denying(EmailDeliveryGuard.Reason reason) {
        if (reason == EmailDeliveryGuard.Reason.ADMITTED) throw new IllegalArgumentException("Use admitting()");
        EmailDeliveryGuard guard = mock(EmailDeliveryGuard.class);
        when(guard.reserve(anyString(), any(EmailDeliveryGuard.Channel.class)))
                .thenReturn(new EmailDeliveryGuard.Admission(reason, null));
        return guard;
    }
}
