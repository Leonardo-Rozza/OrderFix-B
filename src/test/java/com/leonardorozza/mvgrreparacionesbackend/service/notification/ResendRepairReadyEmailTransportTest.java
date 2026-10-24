package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.leonardorozza.mvgrreparacionesbackend.service.email.RepairReadyEmailTemplate;
import com.leonardorozza.mvgrreparacionesbackend.service.email.ResendEmailClient;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.leonardorozza.mvgrreparacionesbackend.service.notification.RepairReadyEmailTransport.Result.*;
import static com.leonardorozza.mvgrreparacionesbackend.support.EmailDeliveryTestFixtures.admitting;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Mocked HTTPS send only; H1 independently verifies the JSON/UTF-8 wire without a provider account. */
class ResendRepairReadyEmailTransportTest {
    private static final String RECIPIENT = "private-recipient@synthetic.invalid";
    private static final String CODE = "ABCD2345";
    private static final String FROM = "OrdenFix <no-reply@synthetic.invalid>";
    private static final String ORIGIN = "https://repair.synthetic.invalid";
    @SuppressWarnings("unchecked")
    private final ObjectProvider<ResendEmailClient> provider = mock(ObjectProvider.class);
    private final ResendEmailClient client = mock(ResendEmailClient.class);
    private final ResendEmailClient.Prepared prepared = mock(ResendEmailClient.Prepared.class);

    @AfterEach void clearOnlyTheSyntheticTransactionMarker() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @ParameterizedTest
    @CsvSource({"false,true,true", "true,false,true", "true,true,false", "false,false,false"})
    void eachDisabledFlagStopsBeforeProviderResolution(boolean capture, boolean enabled, boolean delivery) {
        var permit = mock(RepairReadyEmailTransport.Permit.class);
        assertThat(sender(FROM, ORIGIN, capture, enabled, delivery, "false").send(request(), permit)).isEqualTo(DISABLED);
        verifyNoInteractions(provider, client, permit);
    }

    @ParameterizedTest @NullAndEmptySource @ValueSource(strings = {"true", "FALSE", "yes", "1", " false"})
    void quarantineValuesOtherThanExactFalseStopBeforeProviderResolution(String quarantine) {
        var permit = mock(RepairReadyEmailTransport.Permit.class);
        assertThat(sender(FROM, ORIGIN, true, true, true, quarantine).send(request(), permit)).isEqualTo(DISABLED);
        verifyNoInteractions(provider, client, permit);
    }

    @Test void anActiveCallerTransactionCannotResolveOrInvokeHttps() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        var permit = mock(RepairReadyEmailTransport.Permit.class);
        assertThat(sender().send(request(), permit)).isEqualTo(DISABLED);
        verifyNoInteractions(provider, client, permit);
    }

    @Test void aMissingPermitFailsBeforeProviderResolution() {
        wire();
        assertThat(sender().send(request(), null)).isEqualTo(PRE_SEND_FAILURE);
        verifyNoInteractions(provider, client);
    }

    @ParameterizedTest @ValueSource(strings = {"FALSE", "THROWS"})
    void rejectedInitialPermissionCannotResolveTheProvider(String outcome) {
        wire();
        AtomicInteger calls = new AtomicInteger();
        RepairReadyEmailTransport.Permit permit = () -> {
            calls.incrementAndGet();
            if ("THROWS".equals(outcome)) throw new IllegalStateException("private authorization " + RECIPIENT + " " + CODE);
            return false;
        };
        assertThat(sender().send(request(), permit)).isEqualTo(PRE_SEND_FAILURE);
        assertThat(calls).hasValue(1);
        verifyNoInteractions(provider, client);
    }

    @ParameterizedTest @ValueSource(strings = {"FALSE", "THROWS"})
    void rejectedPermissionAfterMessagePreparationCannotReachSend(String outcome) {
        ResendEmailClient.Prepared message = wire();
        AtomicInteger calls = new AtomicInteger();
        RepairReadyEmailTransport.Permit permit = () -> {
            if (calls.incrementAndGet() == 1) return true;
            verify(client).prepare(any());
            if ("THROWS".equals(outcome)) throw new IllegalStateException("private authorization " + RECIPIENT + " " + CODE);
            return false;
        };
        assertThat(sender().send(request(), permit)).isEqualTo(PRE_SEND_FAILURE);
        assertThat(calls).hasValue(2);
        verify(client).prepare(any());
        verify(client, never()).send(any(ResendEmailClient.Prepared.class));
    }

    @Test void committedPermissionIsCheckedBeforeResolutionAndAfterPreparationImmediatelyBeforeSend() {
        var message = prepared;
        List<String> sequence = new ArrayList<>();
        AtomicInteger calls = new AtomicInteger();
        when(provider.getIfAvailable()).thenAnswer(call -> { sequence.add("provider"); return client; });
        when(client.prepare(any())).thenAnswer(call -> { sequence.add("prepare"); return message; });
        RepairReadyEmailTransport.Permit permit = () -> {
            int checkpoint = calls.incrementAndGet();
            sequence.add("permit" + checkpoint);
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            if (checkpoint == 2) {
                verify(client).prepare(any());
            }
            return true;
        };
        doAnswer(call -> {
            sequence.add("send");
            assertThat(calls).hasValue(2);
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return ResendEmailClient.Result.ACCEPTED;
        }).when(client).send(message);
        assertThat(sender().send(request(), permit)).isEqualTo(ACCEPTED);
        assertThat(sequence).containsExactly("permit1", "provider", "prepare", "permit2", "send");
    }

    @ParameterizedTest @ValueSource(ints = {1, 2})
    void aTransactionIntroducedByEitherPermissionCheckCannotReachSend(int checkpoint) {
        wire();
        AtomicInteger calls = new AtomicInteger();
        RepairReadyEmailTransport.Permit permit = () -> {
            if (calls.incrementAndGet() == checkpoint) TransactionSynchronizationManager.setActualTransactionActive(true);
            return true;
        };
        assertThat(sender().send(request(), permit)).isEqualTo(DISABLED);
        assertThat(calls).hasValue(checkpoint);
        verify(client, never()).send(any(ResendEmailClient.Prepared.class));
        if (checkpoint == 1) verifyNoInteractions(provider, client);
    }

    @Test void aTransactionAppearingDuringPreparationCannotReachSend() {
        when(provider.getIfAvailable()).thenAnswer(invocation -> {
            TransactionSynchronizationManager.setActualTransactionActive(true);
            return client;
        });
        when(client.prepare(any())).thenReturn(prepared);
        assertThat(sender().send(request(), () -> true)).isEqualTo(DISABLED);
        verify(client, never()).send(any(ResendEmailClient.Prepared.class));
    }

    @ParameterizedTest @NullAndEmptySource
    @ValueSource(strings = {"one@synthetic.invalid,two@synthetic.invalid", "Group:one@synthetic.invalid;",
            "Person <one@synthetic.invalid>", "one@synthetic.invalid\r\nBcc:other@synthetic.invalid", "invalid"})
    void unsafeRecipientsAreKnownPreSendFailures(String recipient) {
        assertThat(sender().send(new RepairReadyEmailTransport.Request(recipient, CODE), () -> true)).isEqualTo(PRE_SEND_FAILURE);
        verifyNoInteractions(provider, client);
    }

    @ParameterizedTest @NullAndEmptySource
    @ValueSource(strings = {"http://synthetic.invalid", "ftp://synthetic.invalid", "https://user:password@synthetic.invalid",
            "https://synthetic.invalid/path", "https://synthetic.invalid?secret=value", "https://synthetic.invalid#secret",
            "https://synthetic.invalid\r\n", "https://synthetic.invalid:0", "https://synthetic.invalid:65536"})
    void unsafeOriginsAreRejectedBeforeProviderResolution(String origin) {
        assertThat(sender(FROM, origin, true, true, true, "false").send(request(), () -> true)).isEqualTo(PRE_SEND_FAILURE);
        verifyNoInteractions(provider, client);
    }

    @ParameterizedTest @NullAndEmptySource
    @ValueSource(strings = {"../path", "x/y", "%2fprivate", "?secret=value", "#secret", "x\r\n", "x\"", "x y",
            "x" + "12345678901234567890"})
    void trackingCodeCannotEscapeItsSinglePathSegment(String code) {
        assertThat(sender().send(new RepairReadyEmailTransport.Request(RECIPIENT, code), () -> true)).isEqualTo(PRE_SEND_FAILURE);
        verifyNoInteractions(provider, client);
    }

    @ParameterizedTest @NullAndEmptySource
    @ValueSource(strings = {"one@synthetic.invalid,two@synthetic.invalid", "Group:one@synthetic.invalid;",
            "one@synthetic.invalid\r\nBcc:other@synthetic.invalid", "invalid"})
    void unsafeSenderHeadersCannotResolveTheProvider(String from) {
        assertThat(sender(from, ORIGIN, true, true, true, "false").send(request(), () -> true)).isEqualTo(PRE_SEND_FAILURE);
        verifyNoInteractions(provider, client);
    }

    @Test void aMissingRequestFailsBeforeProviderResolution() {
        assertThat(sender().send(null, () -> true)).isEqualTo(PRE_SEND_FAILURE);
        verifyNoInteractions(provider, client);
    }

    @Test void missingProviderIsKnownBeforeSend() {
        assertThat(sender().send(request(), () -> true)).isEqualTo(PRE_SEND_FAILURE);
        verify(provider).getIfAvailable();
        verifyNoInteractions(client);
    }

    @ParameterizedTest @ValueSource(strings = {"RESOLVE", "PREPARE"})
    void exceptionsBeforeTheSendBoundaryRemainPreSendFailures(String stage) {
        var sensitive = new IllegalStateException("private-provider-credential " + RECIPIENT + " " + CODE);
        if ("RESOLVE".equals(stage)) when(provider.getIfAvailable()).thenThrow(sensitive);
        else {
            when(provider.getIfAvailable()).thenReturn(client);
            when(client.prepare(any())).thenThrow(sensitive);
        }
        assertThat(sender().send(request(), () -> true)).isEqualTo(PRE_SEND_FAILURE);
        verify(client, never()).send(any(ResendEmailClient.Prepared.class));
    }

    @Test void anExceptionAfterApparentAcceptanceIsUncertainAndNeverRetriedInsideTheAdapter() {
        wire();
        AtomicInteger accepted = new AtomicInteger();
        doAnswer(invocation -> {
            accepted.incrementAndGet();
            throw new IllegalStateException("private-provider-credential " + RECIPIENT + " " + CODE);
        }).when(client).send(any(ResendEmailClient.Prepared.class));
        assertThat(sender().send(request(), () -> true)).isEqualTo(UNCERTAIN);
        assertThat(accepted).hasValue(1);
        verify(client, times(1)).send(any(ResendEmailClient.Prepared.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {ORIGIN, ORIGIN + "/", "http://localhost:5173", "http://127.0.0.1:5173", "http://[::1]:5173"})
    void acceptedMessagesContainTheOriginalAlternativesWithTheExistingTrackingLink(String origin) {
        wire();
        assertThat(sender(FROM, origin, true, true, true, "false").send(request(), () -> true)).isEqualTo(ACCEPTED);
        verify(client, times(1)).send(prepared);
        ArgumentCaptor<ResendEmailClient.Message> message = ArgumentCaptor.forClass(ResendEmailClient.Message.class);
        verify(client).prepare(message.capture());
        String link = origin.replaceFirst("/$", "") + "/seguimiento/" + CODE;
        var expected = RepairReadyEmailTemplate.completed(link);
        assertThat(message.getValue().from()).isEqualTo(FROM);
        assertThat(message.getValue().recipient()).isEqualTo(RECIPIENT);
        assertThat(message.getValue().subject()).isEqualTo("Reparación completada · OrdenFix");
        assertThat(message.getValue().text()).isEqualTo(expected.plainText());
        assertThat(message.getValue().html()).isEqualTo(expected.html());
        // H1's real JSON wire asserts one recipient, UTF-8 and exactly these five fields: no CC/BCC or attachments.
        assertThat(message.getValue().toString()).isEqualTo("ResendEmailMessage[redacted]");
    }

    @Test void anAmbiguousHttpsResponseIsUncertainAndNeverRetriedInsideTheAdapter() {
        wire();
        when(client.send(prepared)).thenReturn(ResendEmailClient.Result.UNCERTAIN);
        assertThat(sender().send(request(), () -> true)).isEqualTo(UNCERTAIN);
        verify(client, times(1)).send(prepared);
    }

    @Test void failuresDoNotLogTheRecipientBearerLinkOrProviderCause() {
        var logger = (Logger) LoggerFactory.getLogger(ResendRepairReadyEmailTransport.class);
        var events = new ListAppender<ILoggingEvent>();
        events.setContext(logger.getLoggerContext());
        events.start();
        logger.addAppender(events);
        try {
            wire();
            doThrow(new IllegalStateException("private-provider-credential " + RECIPIENT + " " + CODE))
                    .when(client).send(any(ResendEmailClient.Prepared.class));
            assertThat(sender().send(request(), () -> true)).isEqualTo(UNCERTAIN);
            assertThat(events.list).isEmpty();
        } finally {
            logger.detachAppender(events);
            events.stop();
        }
    }

    @Test void transientRequestRepresentationIsRedacted() {
        assertThat(request().toString()).isEqualTo("RepairReadyEmailRequest[redacted]")
                .doesNotContain(RECIPIENT, CODE);
    }

    private ResendEmailClient.Prepared wire() {
        when(provider.getIfAvailable()).thenReturn(client);
        when(client.prepare(any())).thenReturn(prepared);
        when(client.send(prepared)).thenReturn(ResendEmailClient.Result.ACCEPTED);
        return prepared;
    }

    private ResendRepairReadyEmailTransport sender() { return sender(FROM, ORIGIN, true, true, true, "false"); }
    private ResendRepairReadyEmailTransport sender(String from, String origin, boolean capture,
            boolean enabled, boolean delivery, String quarantine) {
        return new ResendRepairReadyEmailTransport(provider, from, origin, capture, enabled, delivery, quarantine, admitting());
    }
    private RepairReadyEmailTransport.Request request() { return new RepairReadyEmailTransport.Request(RECIPIENT, CODE); }
}
