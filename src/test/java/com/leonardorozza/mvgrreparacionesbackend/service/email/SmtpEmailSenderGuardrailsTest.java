package com.leonardorozza.mvgrreparacionesbackend.service.email;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import static org.mockito.ArgumentMatchers.*;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SmtpEmailSenderGuardrailsTest {
    @Test
    void eightyFirstDailyAttemptDoesNotReachSmtp() {
        JavaMailSender transport = mock(JavaMailSender.class);
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(transport);
        when(transport.createMimeMessage()).thenAnswer(ignored -> new MimeMessage(Session.getInstance(new Properties())));
        EmailDeliveryGuard guard = mock(EmailDeliveryGuard.class);
        var count = new AtomicInteger();
        when(guard.reserve(anyString(), any())).thenAnswer(call -> count.incrementAndGet() <= 80
                ? new EmailDeliveryGuard.Admission(EmailDeliveryGuard.Reason.ADMITTED, mock(EmailDeliveryGuard.Permit.class))
                : new EmailDeliveryGuard.Admission(EmailDeliveryGuard.Reason.DAILY_LIMIT, null));
        when(guard.consume(any(), anyString())).thenReturn(true);
        // The PostgreSQL test independently accredits the shared count; this boundary must honor denial.
        SmtpEmailSender sender = new SmtpEmailSender(provider, true, "noreply@example.test", guard);
        for (int index = 0; index < 81; index++) {
            sender.enviar("recipient" + index + "@example.test", "Verification", "text", "<p>Verification</p>");
        }
        verify(transport, times(80)).send(any(MimeMessage.class));
    }
}
