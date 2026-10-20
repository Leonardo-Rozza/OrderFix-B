package com.leonardorozza.mvgrreparacionesbackend.cuenta.closure;

import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryGuard;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryOutcome;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static com.leonardorozza.mvgrreparacionesbackend.support.EmailDeliveryTestFixtures.admitting;
import static com.leonardorozza.mvgrreparacionesbackend.support.EmailDeliveryTestFixtures.denying;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** SQL responses and SMTP are mocked; no database or network resource is opened. */
class ClosureEmailAdmissionTest {
    private static final String RECIPIENT = "owner@synthetic.invalid";
    private static final Instant NOW = Instant.parse("2026-10-20T12:00:00Z");
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final JavaMailSender mail = mock(JavaMailSender.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);

    @ParameterizedTest
    @EnumSource(value = EmailDeliveryGuard.Reason.class, names = {"DAILY_LIMIT", "COOLDOWN", "UNAVAILABLE"})
    void aLocalDenialIsRetryableNotUncertain(EmailDeliveryGuard.Reason reason) throws Exception {
        wire();
        var guard = denying(reason);
        assertThat(sender(guard).send(event())).isEqualTo(ClosureNotificationPort.Result.RETRYABLE);
        verify(mail, never()).send(any(MimeMessage.class));
        verify(guard).reserve(RECIPIENT, EmailDeliveryGuard.Channel.CLOSURE);
        verify(guard, never()).consume(any(), anyString());
    }

    @Test void aReservationExceptionCannotReachSmtp() throws Exception {
        wire();
        var guard = mock(EmailDeliveryGuard.class);
        when(guard.reserve(anyString(), any())).thenThrow(new IllegalStateException("private database detail"));
        assertThat(sender(guard).send(event())).isEqualTo(ClosureNotificationPort.Result.RETRYABLE);
        verify(mail, never()).send(any(MimeMessage.class));
        verify(guard).record(EmailDeliveryGuard.Channel.CLOSURE, EmailDeliveryOutcome.UNAVAILABLE);
    }

    @Test void aFailedPermitConsumptionIsRetryable() throws Exception {
        wire();
        var guard = admitting();
        when(guard.consume(any(), anyString())).thenReturn(false);
        assertThat(sender(guard).send(event())).isEqualTo(ClosureNotificationPort.Result.RETRYABLE);
        verify(mail, never()).send(any(MimeMessage.class));
    }

    @Test void smtpFailureIsUncertainWithoutASecondReservationOrSend() throws Exception {
        wire();
        var guard = admitting();
        doThrow(new MailSendException("private provider credential"))
                .when(mail).send(any(MimeMessage.class));
        assertThat(sender(guard).send(event())).isEqualTo(ClosureNotificationPort.Result.UNCERTAIN);
        verify(guard, times(1)).reserve(RECIPIENT, EmailDeliveryGuard.Channel.CLOSURE);
        verify(guard, times(1)).consume(any(), eq(RECIPIENT));
        verify(mail, times(1)).send(any(MimeMessage.class));
        verify(guard).record(EmailDeliveryGuard.Channel.CLOSURE, EmailDeliveryOutcome.UNCERTAIN);
    }

    @SuppressWarnings("unchecked")
    private void wire() throws Exception {
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        ResultSet row = mock(ResultSet.class);
        when(row.getString(1)).thenReturn(RECIPIENT);
        for (int column = 2; column <= 4; column++) when(row.getTimestamp(column)).thenReturn(Timestamp.from(NOW.minusSeconds(10)));
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Object>>any(), any(Object[].class)))
                .thenAnswer(call -> List.of(((RowMapper<Object>) call.getArgument(1)).mapRow(row, 0)));
        when(provider.getIfAvailable()).thenReturn(mail);
        when(mail.createMimeMessage()).thenAnswer(ignored -> new MimeMessage(Session.getInstance(new Properties())));
    }
    private ClosureSmtpNotificationAdapter sender(EmailDeliveryGuard guard) {
        return new ClosureSmtpNotificationAdapter(jdbc, manager, Clock.fixed(NOW, ZoneOffset.UTC), provider,
                "Sender <sender@synthetic.invalid>", "https://account.synthetic.invalid", guard);
    }
    private ClosureNotificationPort.Event event() {
        return new ClosureNotificationPort.Event(UUID.randomUUID(), UUID.randomUUID(), 1L, 2L,
                ClosureNotificationPort.Kind.CLOSED, NOW.minusSeconds(10), UUID.randomUUID(), NOW.plusSeconds(120));
    }
}
