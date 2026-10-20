package com.leonardorozza.mvgrreparacionesbackend.service.email;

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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** Only a mocked SMTP transport is ever resolved or invoked. */
class SmtpEmailAdmissionTest {
    private static final String RECIPIENT = "owner@synthetic.invalid";
    private final JavaMailSender mail = mock(JavaMailSender.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);

    @ParameterizedTest
    @EnumSource(value = EmailDeliveryGuard.Reason.class, names = {"DAILY_LIMIT", "COOLDOWN", "UNAVAILABLE"})
    void deniedDirectAdmissionNeverResolvesSmtp(EmailDeliveryGuard.Reason reason) {
        var guard = denying(reason);
        sender(guard).enviar(RECIPIENT, "Verification", "text", "<p>Verification</p>");
        verify(guard).reserve(RECIPIENT, EmailDeliveryGuard.Channel.ACCOUNT);
        verify(guard, never()).consume(any(), anyString());
        verifyNoInteractions(provider, mail);
    }

    @Test void aReservedAccountSendDoesNotReserveAgain() {
        wire();
        var guard = admitting();
        var permit = mock(EmailDeliveryGuard.Permit.class);
        assertThat(sender(guard).enviarReservado(permit, RECIPIENT, "Verification", "text", "<p>Verification</p>"))
                .isEqualTo(EmailDeliveryOutcome.ACCEPTED);
        verify(guard, never()).reserve(anyString(), any());
        verify(guard).consume(permit, RECIPIENT);
        verify(mail).send(any(MimeMessage.class));
        verify(guard).record(EmailDeliveryGuard.Channel.ACCOUNT, EmailDeliveryOutcome.ACCEPTED);
    }

    @Test void disabledMailDoesNotReserveOrConsume() {
        var guard = admitting();
        new SmtpEmailSender(provider, false, "Sender <sender@synthetic.invalid>", guard)
                .enviar(RECIPIENT, "Verification", "text", "<p>Verification</p>");
        verify(guard, never()).reserve(anyString(), any());
        verify(guard, never()).consume(any(), anyString());
        verifyNoInteractions(provider, mail);
    }

    @Test void aMissingOrRefusedPermitNeverReachesSend() {
        wire();
        var guard = mock(EmailDeliveryGuard.class);
        assertThat(sender(guard).enviarReservado(null, RECIPIENT, "Verification", "text", "<p>Verification</p>"))
                .isEqualTo(EmailDeliveryOutcome.UNAVAILABLE);
        verify(mail, never()).send(any(MimeMessage.class));
        verify(guard, never()).reserve(anyString(), any());
    }

    @Test void reservationExceptionsAreKnownPreSendFailures() {
        var guard = mock(EmailDeliveryGuard.class);
        when(guard.reserve(anyString(), any())).thenThrow(new IllegalStateException("private database detail"));
        sender(guard).enviar(RECIPIENT, "Verification", "text", "<p>Verification</p>");
        verifyNoInteractions(provider, mail);
        verify(guard).record(EmailDeliveryGuard.Channel.ACCOUNT, EmailDeliveryOutcome.UNAVAILABLE);
    }

    @Test void anSmtpExceptionIsObservableUncertainAndNeverRetried() {
        wire();
        var guard = admitting();
        var permit = mock(EmailDeliveryGuard.Permit.class);
        doThrow(new MailSendException("private provider credential"))
                .when(mail).send(any(MimeMessage.class));
        assertThat(sender(guard).enviarReservado(permit, RECIPIENT, "Verification", "text", "<p>Verification</p>"))
                .isEqualTo(EmailDeliveryOutcome.UNCERTAIN);
        verify(mail, times(1)).send(any(MimeMessage.class));
        verify(guard, never()).reserve(anyString(), any());
        verify(guard).consume(permit, RECIPIENT);
        verify(guard).record(EmailDeliveryGuard.Channel.ACCOUNT, EmailDeliveryOutcome.UNCERTAIN);
    }

    @Test void aLegacySenderCannotSilentlyAcceptAReservedSend() {
        EmailSender legacy = (recipient, subject, html) -> { throw new AssertionError("Must not bypass reservation"); };
        assertThatThrownBy(() -> legacy.enviarReservado(null, RECIPIENT, "Verification", "text", "html"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private void wire() {
        when(provider.getIfAvailable()).thenReturn(mail);
        when(mail.createMimeMessage()).thenAnswer(ignored -> new MimeMessage(Session.getInstance(new Properties())));
    }
    private SmtpEmailSender sender(EmailDeliveryGuard guard) {
        return new SmtpEmailSender(provider, true, "Sender <sender@synthetic.invalid>", guard);
    }
}
