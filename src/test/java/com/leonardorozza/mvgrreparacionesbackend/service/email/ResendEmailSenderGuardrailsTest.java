package com.leonardorozza.mvgrreparacionesbackend.service.email;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ResendEmailSenderGuardrailsTest {
    @Test
    void eightyFirstDailyAttemptDoesNotReachHttps() {
        ResendEmailClient transport = mock(ResendEmailClient.class);
        ObjectProvider<ResendEmailClient> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(transport);
        when(transport.prepare(any())).thenReturn(mock(ResendEmailClient.Prepared.class));
        when(transport.send(any())).thenReturn(ResendEmailClient.Result.ACCEPTED);
        EmailDeliveryGuard guard = mock(EmailDeliveryGuard.class);
        var count = new AtomicInteger();
        when(guard.reserve(anyString(), any())).thenAnswer(call -> count.incrementAndGet() <= 80
                ? new EmailDeliveryGuard.Admission(EmailDeliveryGuard.Reason.ADMITTED, mock(EmailDeliveryGuard.Permit.class))
                : new EmailDeliveryGuard.Admission(EmailDeliveryGuard.Reason.DAILY_LIMIT, null));
        when(guard.consume(any(), anyString())).thenReturn(true);
        // The PostgreSQL test independently accredits the shared count; this boundary must honor denial.
        ResendEmailSender sender = new ResendEmailSender(provider, true, "noreply@example.test", guard);
        for (int index = 0; index < 81; index++) {
            sender.enviar("recipient" + index + "@example.test", "Verification", "text", "<p>Verification</p>");
        }
        verify(transport, times(80)).prepare(any());
        verify(transport, times(80)).send(any());
    }
}
