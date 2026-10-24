package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryGuard;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryOutcome;
import com.leonardorozza.mvgrreparacionesbackend.service.email.ResendEmailClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.ObjectProvider;


import static com.leonardorozza.mvgrreparacionesbackend.support.EmailDeliveryTestFixtures.admitting;
import static com.leonardorozza.mvgrreparacionesbackend.support.EmailDeliveryTestFixtures.denying;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RepairReadyEmailAdmissionTest {
    private static final String RECIPIENT = "owner@synthetic.invalid";
    private final ResendEmailClient client = mock(ResendEmailClient.class);
    private final ResendEmailClient.Prepared prepared = mock(ResendEmailClient.Prepared.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<ResendEmailClient> provider = mock(ObjectProvider.class);

    @ParameterizedTest
    @EnumSource(value = EmailDeliveryGuard.Reason.class, names = {"DAILY_LIMIT", "COOLDOWN", "UNAVAILABLE"})
    void deniedAdmissionIsPreSendNotUncertain(EmailDeliveryGuard.Reason reason) {
        wire();
        var guard = denying(reason);
        assertThat(sender(guard).send(request(), () -> true)).isEqualTo(RepairReadyEmailTransport.Result.PRE_SEND_FAILURE);
        verify(client, never()).send(any(ResendEmailClient.Prepared.class));
        verify(guard).reserve(RECIPIENT, EmailDeliveryGuard.Channel.REPAIR);
        verify(guard, never()).consume(any(), anyString());
    }

    @Test void aDatabaseExceptionBeforeHttpsRemainsPreSend() {
        wire();
        var guard = mock(EmailDeliveryGuard.class);
        when(guard.reserve(anyString(), any())).thenThrow(new IllegalStateException("private database detail"));
        assertThat(sender(guard).send(request(), () -> true)).isEqualTo(RepairReadyEmailTransport.Result.PRE_SEND_FAILURE);
        verify(client, never()).send(any(ResendEmailClient.Prepared.class));
        verify(guard).record(EmailDeliveryGuard.Channel.REPAIR, EmailDeliveryOutcome.UNAVAILABLE);
    }

    @Test void aRefusedPermitNeverSends() {
        wire();
        var guard = admitting();
        when(guard.consume(any(), anyString())).thenReturn(false);
        assertThat(sender(guard).send(request(), () -> true)).isEqualTo(RepairReadyEmailTransport.Result.PRE_SEND_FAILURE);
        verify(client, never()).send(any(ResendEmailClient.Prepared.class));
    }

    @Test void aPhysicalAttemptConsumesOnePermitAndKeepsHttpsAmbiguity() {
        wire();
        var guard = admitting();
        doThrow(new IllegalStateException("private provider credential"))
                .when(client).send(any(ResendEmailClient.Prepared.class));
        assertThat(sender(guard).send(request(), () -> true)).isEqualTo(RepairReadyEmailTransport.Result.UNCERTAIN);
        verify(guard, times(1)).reserve(RECIPIENT, EmailDeliveryGuard.Channel.REPAIR);
        verify(guard, times(1)).consume(any(), eq(RECIPIENT));
        verify(client, times(1)).send(any(ResendEmailClient.Prepared.class));
        verify(guard).record(EmailDeliveryGuard.Channel.REPAIR, EmailDeliveryOutcome.UNCERTAIN);
    }

    @Test void messagePreparationPrecedesOneReservationAndFinalConsumption() {
        wire();
        var guard = admitting();
        assertThat(sender(guard).send(request(), () -> true)).isEqualTo(RepairReadyEmailTransport.Result.ACCEPTED);
        var order = inOrder(client, guard);
        order.verify(client).prepare(any());
        order.verify(guard).reserve(RECIPIENT, EmailDeliveryGuard.Channel.REPAIR);
        order.verify(guard).consume(any(), eq(RECIPIENT));
        order.verify(client).send(prepared);
        verify(guard, times(1)).reserve(RECIPIENT, EmailDeliveryGuard.Channel.REPAIR);
        verify(guard, times(1)).consume(any(), eq(RECIPIENT));
    }

    @Test void missingApiCredentialsFailBeforeReservationOrConsumption() {
        var guard = admitting();
        try (var unconfigured = new ResendEmailClient("")) {
            when(provider.getIfAvailable()).thenReturn(unconfigured);
            assertThat(sender(guard).send(request(), () -> true)).isEqualTo(RepairReadyEmailTransport.Result.PRE_SEND_FAILURE);
        }
        verify(guard, never()).reserve(anyString(), any());
        verify(guard, never()).consume(any(), anyString());
        verify(guard).record(EmailDeliveryGuard.Channel.REPAIR, EmailDeliveryOutcome.PRE_SEND_FAILURE);
    }

    @Test void failedPreparationDoesNotReserveConsumeOrSend() {
        wire();
        var guard = admitting();
        doThrow(new IllegalStateException("private preparation detail")).when(client).prepare(any());
        assertThat(sender(guard).send(request(), () -> true)).isEqualTo(RepairReadyEmailTransport.Result.PRE_SEND_FAILURE);
        verify(guard, never()).reserve(anyString(), any());
        verify(guard, never()).consume(any(), anyString());
        verify(client, never()).send(any());
    }

    private void wire() {
        when(provider.getIfAvailable()).thenReturn(client);
        when(client.prepare(any())).thenReturn(prepared);
        when(client.send(prepared)).thenReturn(ResendEmailClient.Result.ACCEPTED);
    }
    private ResendRepairReadyEmailTransport sender(EmailDeliveryGuard guard) {
        return new ResendRepairReadyEmailTransport(provider, "Sender <sender@synthetic.invalid>",
                "https://repair.synthetic.invalid", true, true, true, "false", guard);
    }
    private RepairReadyEmailTransport.Request request() {
        return new RepairReadyEmailTransport.Request(RECIPIENT, "ABCD2345");
    }
}
