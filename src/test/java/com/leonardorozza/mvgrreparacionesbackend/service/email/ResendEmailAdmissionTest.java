package com.leonardorozza.mvgrreparacionesbackend.service.email;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import static com.leonardorozza.mvgrreparacionesbackend.support.EmailDeliveryTestFixtures.admitting;
import static com.leonardorozza.mvgrreparacionesbackend.support.EmailDeliveryTestFixtures.denying;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** Only a mocked HTTPS client is resolved or invoked; business admission remains mandatory. */
class ResendEmailAdmissionTest {
    private static final String RECIPIENT = "owner@synthetic.invalid";
    private final ResendEmailClient client = mock(ResendEmailClient.class);
    private final ResendEmailClient.Prepared prepared = mock(ResendEmailClient.Prepared.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<ResendEmailClient> provider = mock(ObjectProvider.class);

    @ParameterizedTest
    @EnumSource(value = EmailDeliveryGuard.Reason.class, names = {"DISABLED", "DAILY_LIMIT", "COOLDOWN", "UNAVAILABLE"})
    void deniedDirectAdmissionNeverResolvesHttps(EmailDeliveryGuard.Reason reason) {
        var guard = denying(reason);
        sender(guard).enviar(RECIPIENT, "Verification", "text", "<p>Verification</p>");
        verify(guard).reserve(RECIPIENT, EmailDeliveryGuard.Channel.ACCOUNT);
        verify(guard, never()).consume(any(), anyString());
        verifyNoInteractions(provider, client);
    }

    @Test void aReservedAccountSendPreparesBeforeConsumingAndDoesNotReserveAgain() {
        wire();
        var guard = admitting();
        var permit = mock(EmailDeliveryGuard.Permit.class);
        assertThat(sender(guard).enviarReservado(permit, RECIPIENT, "Verification", "text", "<p>Verification</p>"))
                .isEqualTo(EmailDeliveryOutcome.ACCEPTED);
        verify(guard, never()).reserve(anyString(), any());
        var order = inOrder(provider, client, guard);
        order.verify(provider).getIfAvailable();
        order.verify(client).prepare(any());
        order.verify(guard).consume(permit, RECIPIENT);
        order.verify(client).send(prepared);
        order.verify(guard).record(EmailDeliveryGuard.Channel.ACCOUNT, EmailDeliveryOutcome.ACCEPTED);
        order.verifyNoMoreInteractions();
    }

    @Test void onlyTheReservedSendThatNamesAReplyAddressCarriesOne() {
        wire();
        var permit = mock(EmailDeliveryGuard.Permit.class);
        var sender = sender(admitting());
        sender.enviarReservado(permit, RECIPIENT, "Verification", "text", "<p>Verification</p>", "ana@synthetic.invalid");
        sender.enviarReservado(permit, RECIPIENT, "Verification", "text", "<p>Verification</p>");
        sender.enviar(RECIPIENT, "Verification", "text", "<p>Verification</p>");
        var sent = ArgumentCaptor.forClass(ResendEmailClient.Message.class);
        verify(client, times(3)).prepare(sent.capture());
        assertThat(sent.getAllValues()).extracting(ResendEmailClient.Message::replyTo)
                .containsExactly("ana@synthetic.invalid", null, null);
    }

    @Test void directDeliveryReservesExactlyOnceBeforePreparingTheMessage() {
        wire();
        var guard = admitting();
        sender(guard).enviar(RECIPIENT, "Verification", "text", "<p>Verification</p>");
        var order = inOrder(guard, provider, client);
        order.verify(guard).reserve(RECIPIENT, EmailDeliveryGuard.Channel.ACCOUNT);
        order.verify(provider).getIfAvailable();
        order.verify(client).prepare(any());
        order.verify(guard).consume(any(), eq(RECIPIENT));
        order.verify(client).send(prepared);
        order.verify(guard).record(EmailDeliveryGuard.Channel.ACCOUNT, EmailDeliveryOutcome.ACCEPTED);
        order.verifyNoMoreInteractions();
    }

    @Test void disabledMailDoesNotReserveConsumeOrResolveForEitherPublicContract() {
        var guard = admitting();
        var disabled = new ResendEmailSender(provider, false, "Sender <sender@synthetic.invalid>", guard);
        disabled.enviar(RECIPIENT, "Verification", "text", "<p>Verification</p>");
        assertThat(disabled.enviarReservado(null, RECIPIENT, "Verification", "text", "<p>Verification</p>"))
                .isEqualTo(EmailDeliveryOutcome.DISABLED);
        verify(guard, never()).reserve(anyString(), any());
        verify(guard, never()).consume(any(), anyString());
        verifyNoInteractions(provider, client);
    }

    @Test void aMissingOrRefusedPermitNeverReachesSend() {
        wire();
        var guard = mock(EmailDeliveryGuard.class);
        assertThat(sender(guard).enviarReservado(null, RECIPIENT, "Verification", "text", "<p>Verification</p>"))
                .isEqualTo(EmailDeliveryOutcome.UNAVAILABLE);
        verify(client, never()).send(any());
        verify(guard, never()).reserve(anyString(), any());
    }

    @Test void reservationExceptionsAreKnownPreSendFailures() {
        var guard = mock(EmailDeliveryGuard.class);
        when(guard.reserve(anyString(), any())).thenThrow(new IllegalStateException("private database detail"));
        sender(guard).enviar(RECIPIENT, "Verification", "text", "<p>Verification</p>");
        verifyNoInteractions(provider, client);
        verify(guard).record(EmailDeliveryGuard.Channel.ACCOUNT, EmailDeliveryOutcome.UNAVAILABLE);
    }

    @Test void preparationFailureDoesNotConsumeTheReservedPermitOrSend() {
        wire();
        var guard = admitting();
        when(client.prepare(any())).thenThrow(new IllegalArgumentException("private content"));
        assertThat(sender(guard).enviarReservado(mock(EmailDeliveryGuard.Permit.class), RECIPIENT,
                "Verification", "text", "<p>Verification</p>"))
                .isEqualTo(EmailDeliveryOutcome.PRE_SEND_FAILURE);
        verify(guard, never()).consume(any(), anyString());
        verify(client, never()).send(any());
        verify(guard).record(EmailDeliveryGuard.Channel.ACCOUNT, EmailDeliveryOutcome.PRE_SEND_FAILURE);
    }

    @Test void missingApiCredentialsDoNotConsumeTheReservedPermit() {
        var guard = admitting();
        try (var unconfigured = new ResendEmailClient("")) {
            when(provider.getIfAvailable()).thenReturn(unconfigured);
            assertThat(sender(guard).enviarReservado(mock(EmailDeliveryGuard.Permit.class), RECIPIENT,
                    "Verification", "text", "<p>Verification</p>"))
                    .isEqualTo(EmailDeliveryOutcome.PRE_SEND_FAILURE);
        }
        verify(guard, never()).consume(any(), anyString());
        verify(guard).record(EmailDeliveryGuard.Channel.ACCOUNT, EmailDeliveryOutcome.PRE_SEND_FAILURE);
    }

    @Test void consumptionFailureStopsBeforeHttps() {
        wire();
        var guard = admitting();
        when(guard.consume(any(), anyString())).thenThrow(new IllegalStateException("private database detail"));
        assertThat(sender(guard).enviarReservado(mock(EmailDeliveryGuard.Permit.class), RECIPIENT,
                "Verification", "text", "<p>Verification</p>"))
                .isEqualTo(EmailDeliveryOutcome.UNAVAILABLE);
        verify(client, never()).send(any());
        verify(guard).record(EmailDeliveryGuard.Channel.ACCOUNT, EmailDeliveryOutcome.UNAVAILABLE);
    }

    @Test void anHttpsExceptionIsObservableUncertainAndNeverRetried() {
        wire();
        var guard = admitting();
        var permit = mock(EmailDeliveryGuard.Permit.class);
        when(client.send(prepared)).thenThrow(new IllegalStateException("private provider credential"));
        assertUncertainOnce(guard, permit);
    }

    @Test void anAmbiguousProviderResultIsObservableUncertainAndNeverRetried() {
        wire();
        var guard = admitting();
        var permit = mock(EmailDeliveryGuard.Permit.class);
        when(client.send(prepared)).thenReturn(ResendEmailClient.Result.UNCERTAIN);
        assertUncertainOnce(guard, permit);
    }

    @Test void aLegacySenderCannotSilentlyAcceptAReservedSend() {
        EmailSender legacy = (recipient, subject, html) -> { throw new AssertionError("Must not bypass reservation"); };
        assertThatThrownBy(() -> legacy.enviarReservado(null, RECIPIENT, "Verification", "text", "html"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> legacy.enviarReservado(null, RECIPIENT, "Verification", "text", "html", "ana@synthetic.invalid"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private void assertUncertainOnce(EmailDeliveryGuard guard, EmailDeliveryGuard.Permit permit) {
        assertThat(sender(guard).enviarReservado(permit, RECIPIENT, "Verification", "text", "<p>Verification</p>"))
                .isEqualTo(EmailDeliveryOutcome.UNCERTAIN);
        verify(client, times(1)).send(prepared);
        verify(guard, never()).reserve(anyString(), any());
        verify(guard).consume(permit, RECIPIENT);
        verify(guard).record(EmailDeliveryGuard.Channel.ACCOUNT, EmailDeliveryOutcome.UNCERTAIN);
    }

    private void wire() {
        when(provider.getIfAvailable()).thenReturn(client);
        when(client.prepare(any())).thenReturn(prepared);
        when(client.send(prepared)).thenReturn(ResendEmailClient.Result.ACCEPTED);
    }
    private ResendEmailSender sender(EmailDeliveryGuard guard) {
        return new ResendEmailSender(provider, true, "Sender <sender@synthetic.invalid>", guard);
    }
}
