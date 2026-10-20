package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryGuard;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryOutcome;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.Properties;

import static com.leonardorozza.mvgrreparacionesbackend.support.EmailDeliveryTestFixtures.admitting;
import static com.leonardorozza.mvgrreparacionesbackend.support.EmailDeliveryTestFixtures.denying;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RepairReadyEmailAdmissionTest {
    private static final String RECIPIENT = "owner@synthetic.invalid";
    private final JavaMailSender mail = mock(JavaMailSender.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);

    @ParameterizedTest
    @EnumSource(value = EmailDeliveryGuard.Reason.class, names = {"DAILY_LIMIT", "COOLDOWN", "UNAVAILABLE"})
    void deniedAdmissionIsPreSendNotUncertain(EmailDeliveryGuard.Reason reason) {
        wire();
        var guard = denying(reason);
        assertThat(sender(guard).send(request(), () -> true)).isEqualTo(RepairReadyEmailTransport.Result.PRE_SEND_FAILURE);
        verify(mail, never()).send(any(MimeMessage.class));
        verify(guard).reserve(RECIPIENT, EmailDeliveryGuard.Channel.REPAIR);
        verify(guard, never()).consume(any(), anyString());
    }

    @Test void aDatabaseExceptionBeforeSmtpRemainsPreSend() {
        wire();
        var guard = mock(EmailDeliveryGuard.class);
        when(guard.reserve(anyString(), any())).thenThrow(new IllegalStateException("private database detail"));
        assertThat(sender(guard).send(request(), () -> true)).isEqualTo(RepairReadyEmailTransport.Result.PRE_SEND_FAILURE);
        verify(mail, never()).send(any(MimeMessage.class));
        verify(guard).record(EmailDeliveryGuard.Channel.REPAIR, EmailDeliveryOutcome.UNAVAILABLE);
    }

    @Test void aRefusedPermitNeverSends() {
        wire();
        var guard = admitting();
        when(guard.consume(any(), anyString())).thenReturn(false);
        assertThat(sender(guard).send(request(), () -> true)).isEqualTo(RepairReadyEmailTransport.Result.PRE_SEND_FAILURE);
        verify(mail, never()).send(any(MimeMessage.class));
    }

    @Test void aPhysicalAttemptConsumesOnePermitAndKeepsSmtpAmbiguity() {
        wire();
        var guard = admitting();
        doThrow(new MailSendException("private provider credential"))
                .when(mail).send(any(MimeMessage.class));
        assertThat(sender(guard).send(request(), () -> true)).isEqualTo(RepairReadyEmailTransport.Result.UNCERTAIN);
        verify(guard, times(1)).reserve(RECIPIENT, EmailDeliveryGuard.Channel.REPAIR);
        verify(guard, times(1)).consume(any(), eq(RECIPIENT));
        verify(mail, times(1)).send(any(MimeMessage.class));
        verify(guard).record(EmailDeliveryGuard.Channel.REPAIR, EmailDeliveryOutcome.UNCERTAIN);
    }

    private void wire() {
        when(provider.getIfAvailable()).thenReturn(mail);
        when(mail.createMimeMessage()).thenAnswer(ignored -> new MimeMessage(Session.getInstance(new Properties())));
    }
    private SmtpRepairReadyEmailTransport sender(EmailDeliveryGuard guard) {
        return new SmtpRepairReadyEmailTransport(provider, "Sender <sender@synthetic.invalid>",
                "https://repair.synthetic.invalid", true, true, true, "false", guard);
    }
    private RepairReadyEmailTransport.Request request() {
        return new RepairReadyEmailTransport.Request(RECIPIENT, "ABCD2345");
    }
}
