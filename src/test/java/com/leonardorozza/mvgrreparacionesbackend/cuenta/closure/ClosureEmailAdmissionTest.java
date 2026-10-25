package com.leonardorozza.mvgrreparacionesbackend.cuenta.closure;

import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryGuard;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryOutcome;
import com.leonardorozza.mvgrreparacionesbackend.service.email.ResendEmailClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.leonardorozza.mvgrreparacionesbackend.support.EmailDeliveryTestFixtures.admitting;
import static com.leonardorozza.mvgrreparacionesbackend.support.EmailDeliveryTestFixtures.denying;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** SQL responses and HTTPS transport are mocked; no database or network resource is opened. */
class ClosureEmailAdmissionTest {
    private static final String RECIPIENT = "owner@synthetic.invalid";
    private static final Instant NOW = Instant.parse("2026-10-20T12:00:00Z");
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final ResendEmailClient client = mock(ResendEmailClient.class);
    private final ResendEmailClient.Prepared prepared = mock(ResendEmailClient.Prepared.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<ResendEmailClient> provider = mock(ObjectProvider.class);

    @ParameterizedTest
    @EnumSource(value = EmailDeliveryGuard.Reason.class, names = {"DAILY_LIMIT", "COOLDOWN", "UNAVAILABLE"})
    void aLocalDenialIsRetryableNotUncertain(EmailDeliveryGuard.Reason reason) throws Exception {
        wire();
        var guard = denying(reason);
        assertThat(sender(guard).send(event())).isEqualTo(ClosureNotificationPort.Result.RETRYABLE);
        verify(client, never()).send(any(ResendEmailClient.Prepared.class));
        verify(guard).reserve(RECIPIENT, EmailDeliveryGuard.Channel.CLOSURE);
        verify(guard, never()).consume(any(), anyString());
    }

    @Test void aReservationExceptionCannotReachHttps() throws Exception {
        wire();
        var guard = mock(EmailDeliveryGuard.class);
        when(guard.reserve(anyString(), any())).thenThrow(new IllegalStateException("private database detail"));
        assertThat(sender(guard).send(event())).isEqualTo(ClosureNotificationPort.Result.RETRYABLE);
        verify(client, never()).send(any(ResendEmailClient.Prepared.class));
        verify(guard).record(EmailDeliveryGuard.Channel.CLOSURE, EmailDeliveryOutcome.UNAVAILABLE);
    }

    @Test void aFailedPermitConsumptionIsRetryable() throws Exception {
        wire();
        var guard = admitting();
        when(guard.consume(any(), anyString())).thenReturn(false);
        assertThat(sender(guard).send(event())).isEqualTo(ClosureNotificationPort.Result.RETRYABLE);
        verify(client, never()).send(any(ResendEmailClient.Prepared.class));
    }

    @Test void httpsFailureIsUncertainWithoutASecondReservationOrSend() throws Exception {
        wire();
        var guard = admitting();
        when(client.send(prepared)).thenThrow(new IllegalStateException("private provider credential"));
        assertThat(sender(guard).send(event())).isEqualTo(ClosureNotificationPort.Result.UNCERTAIN);
        verify(guard, times(1)).reserve(RECIPIENT, EmailDeliveryGuard.Channel.CLOSURE);
        verify(guard, times(1)).consume(any(), eq(RECIPIENT));
        verify(client, times(1)).send(prepared);
        verify(guard).record(EmailDeliveryGuard.Channel.CLOSURE, EmailDeliveryOutcome.UNCERTAIN);
    }

    @Test void anAmbiguousHttpsResultIsUncertainWithoutRetry() throws Exception {
        wire();
        var guard = admitting();
        when(client.send(prepared)).thenReturn(ResendEmailClient.Result.UNCERTAIN);
        assertThat(sender(guard).send(event())).isEqualTo(ClosureNotificationPort.Result.UNCERTAIN);
        verify(guard, times(1)).reserve(RECIPIENT, EmailDeliveryGuard.Channel.CLOSURE);
        verify(guard, times(1)).consume(any(), eq(RECIPIENT));
        verify(client, times(1)).send(prepared);
        verify(guard).record(EmailDeliveryGuard.Channel.CLOSURE, EmailDeliveryOutcome.UNCERTAIN);
    }

    @Test void preparationFailureCannotReserveOrConsumeAdmission() throws Exception {
        wire();
        var guard = admitting();
        when(client.prepare(any())).thenThrow(new IllegalStateException("private provider credential"));
        assertThat(sender(guard).send(event())).isEqualTo(ClosureNotificationPort.Result.RETRYABLE);
        verify(guard, never()).reserve(anyString(), any());
        verify(guard, never()).consume(any(), anyString());
        verify(client, never()).send(any());
    }

    @Test void freshOwnerReadAfterReservationStopsBeforeConsumption() throws Exception {
        ResultSet row = wire();
        var guard = admitting();
        when(guard.reserve(RECIPIENT, EmailDeliveryGuard.Channel.CLOSURE)).thenAnswer(call -> {
            when(row.getString(1)).thenReturn("replacement@synthetic.invalid");
            return new EmailDeliveryGuard.Admission(EmailDeliveryGuard.Reason.ADMITTED,
                    mock(EmailDeliveryGuard.Permit.class));
        });
        assertThat(sender(guard).send(event())).isEqualTo(ClosureNotificationPort.Result.UNCERTAIN);
        verify(client).prepare(any());
        verify(guard, never()).consume(any(), anyString());
        verify(client, never()).send(any());
    }

    @SuppressWarnings("unchecked")
    private ResultSet wire() throws Exception {
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        ResultSet row = mock(ResultSet.class);
        when(row.getString(1)).thenReturn(RECIPIENT);
        for (int column = 2; column <= 4; column++) when(row.getTimestamp(column)).thenReturn(Timestamp.from(NOW.minusSeconds(10)));
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Object>>any(), any(Object[].class)))
                .thenAnswer(call -> List.of(((RowMapper<Object>) call.getArgument(1)).mapRow(row, 0)));
        when(provider.getIfAvailable()).thenReturn(client);
        when(client.prepare(any())).thenReturn(prepared);
        when(client.send(prepared)).thenReturn(ResendEmailClient.Result.ACCEPTED);
        return row;
    }
    private ClosureResendNotificationAdapter sender(EmailDeliveryGuard guard) {
        return new ClosureResendNotificationAdapter(jdbc, manager, Clock.fixed(NOW, ZoneOffset.UTC), provider,
                "Sender <sender@synthetic.invalid>", "https://account.synthetic.invalid", guard);
    }
    private ClosureNotificationPort.Event event() {
        return new ClosureNotificationPort.Event(UUID.randomUUID(), UUID.randomUUID(), 1L, 2L,
                ClosureNotificationPort.Kind.CLOSED, NOW.minusSeconds(10), UUID.randomUUID(), NOW.plusSeconds(120));
    }
}
