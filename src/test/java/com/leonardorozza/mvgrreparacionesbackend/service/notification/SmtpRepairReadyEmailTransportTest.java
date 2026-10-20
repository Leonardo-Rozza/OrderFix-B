package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.leonardorozza.mvgrreparacionesbackend.service.email.RepairReadyEmailTemplate;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.ContentType;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

import static com.leonardorozza.mvgrreparacionesbackend.service.notification.RepairReadyEmailTransport.Result.*;
import static com.leonardorozza.mvgrreparacionesbackend.support.EmailDeliveryTestFixtures.admitting;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.*;

/** Mocked send only: all MIME bytes stay in memory and never open a socket. */
class SmtpRepairReadyEmailTransportTest {
    private static final String RECIPIENT = "private-recipient@synthetic.invalid";
    private static final String CODE = "ABCD2345";
    private static final String FROM = "OrdenFix <no-reply@synthetic.invalid>";
    private static final String ORIGIN = "https://repair.synthetic.invalid";
    @SuppressWarnings("unchecked")
    private final ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
    private final JavaMailSender mail = mock(JavaMailSender.class);

    @AfterEach void clearOnlyTheSyntheticTransactionMarker() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @ParameterizedTest
    @CsvSource({"false,true,true", "true,false,true", "true,true,false", "false,false,false"})
    void eachDisabledFlagStopsBeforeProviderResolution(boolean capture, boolean enabled, boolean delivery) {
        var permit = mock(RepairReadyEmailTransport.Permit.class);
        assertThat(sender(FROM, ORIGIN, capture, enabled, delivery, "false").send(request(), permit)).isEqualTo(DISABLED);
        verifyNoInteractions(provider, mail, permit);
    }

    @ParameterizedTest @NullAndEmptySource @ValueSource(strings = {"true", "FALSE", "yes", "1", " false"})
    void quarantineValuesOtherThanExactFalseStopBeforeProviderResolution(String quarantine) {
        var permit = mock(RepairReadyEmailTransport.Permit.class);
        assertThat(sender(FROM, ORIGIN, true, true, true, quarantine).send(request(), permit)).isEqualTo(DISABLED);
        verifyNoInteractions(provider, mail, permit);
    }

    @Test void anActiveCallerTransactionCannotResolveOrInvokeSmtp() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        var permit = mock(RepairReadyEmailTransport.Permit.class);
        assertThat(sender().send(request(), permit)).isEqualTo(DISABLED);
        verifyNoInteractions(provider, mail, permit);
    }

    @Test void aMissingPermitFailsBeforeProviderResolution() {
        wire();
        assertThat(sender().send(request(), null)).isEqualTo(PRE_SEND_FAILURE);
        verifyNoInteractions(provider, mail);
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
        verifyNoInteractions(provider, mail);
    }

    @ParameterizedTest @ValueSource(strings = {"FALSE", "THROWS"})
    void rejectedPermissionAfterMimePreparationCannotReachSend(String outcome) {
        MimeMessage message = wire();
        AtomicInteger calls = new AtomicInteger();
        RepairReadyEmailTransport.Permit permit = () -> {
            if (calls.incrementAndGet() == 1) return true;
            assertThatCode(() -> assertThat(message.getContent()).isInstanceOf(MimeMultipart.class))
                    .doesNotThrowAnyException();
            if ("THROWS".equals(outcome)) throw new IllegalStateException("private authorization " + RECIPIENT + " " + CODE);
            return false;
        };
        assertThat(sender().send(request(), permit)).isEqualTo(PRE_SEND_FAILURE);
        assertThat(calls).hasValue(2);
        verify(mail).createMimeMessage();
        verify(mail, never()).send(any(MimeMessage.class));
    }

    @Test void committedPermissionIsCheckedBeforeResolutionAndAfterMimeImmediatelyBeforeSend() {
        var message = new MimeMessage(Session.getInstance(new Properties()));
        List<String> sequence = new ArrayList<>();
        AtomicInteger calls = new AtomicInteger();
        when(provider.getIfAvailable()).thenAnswer(call -> { sequence.add("provider"); return mail; });
        when(mail.createMimeMessage()).thenAnswer(call -> { sequence.add("mime"); return message; });
        RepairReadyEmailTransport.Permit permit = () -> {
            int checkpoint = calls.incrementAndGet();
            sequence.add("permit" + checkpoint);
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            if (checkpoint == 2) {
                assertThatCode(() -> assertThat(message.getContent()).isInstanceOf(MimeMultipart.class))
                        .doesNotThrowAnyException();
            }
            return true;
        };
        doAnswer(call -> {
            sequence.add("send");
            assertThat(calls).hasValue(2);
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return null;
        }).when(mail).send(message);
        assertThat(sender().send(request(), permit)).isEqualTo(ACCEPTED);
        assertThat(sequence).containsExactly("permit1", "provider", "mime", "permit2", "send");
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
        verify(mail, never()).send(any(MimeMessage.class));
        if (checkpoint == 1) verifyNoInteractions(provider, mail);
    }

    @Test void aTransactionAppearingDuringPreparationCannotReachSend() {
        when(provider.getIfAvailable()).thenAnswer(invocation -> {
            TransactionSynchronizationManager.setActualTransactionActive(true);
            return mail;
        });
        when(mail.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        assertThat(sender().send(request(), () -> true)).isEqualTo(DISABLED);
        verify(mail, never()).send(any(MimeMessage.class));
    }

    @ParameterizedTest @NullAndEmptySource
    @ValueSource(strings = {"one@synthetic.invalid,two@synthetic.invalid", "Group:one@synthetic.invalid;",
            "Person <one@synthetic.invalid>", "one@synthetic.invalid\r\nBcc:other@synthetic.invalid", "invalid"})
    void unsafeRecipientsAreKnownPreSendFailures(String recipient) {
        assertThat(sender().send(new RepairReadyEmailTransport.Request(recipient, CODE), () -> true)).isEqualTo(PRE_SEND_FAILURE);
        verifyNoInteractions(provider, mail);
    }

    @ParameterizedTest @NullAndEmptySource
    @ValueSource(strings = {"http://synthetic.invalid", "ftp://synthetic.invalid", "https://user:password@synthetic.invalid",
            "https://synthetic.invalid/path", "https://synthetic.invalid?secret=value", "https://synthetic.invalid#secret",
            "https://synthetic.invalid\r\n", "https://synthetic.invalid:0", "https://synthetic.invalid:65536"})
    void unsafeOriginsAreRejectedBeforeProviderResolution(String origin) {
        assertThat(sender(FROM, origin, true, true, true, "false").send(request(), () -> true)).isEqualTo(PRE_SEND_FAILURE);
        verifyNoInteractions(provider, mail);
    }

    @ParameterizedTest @NullAndEmptySource
    @ValueSource(strings = {"../path", "x/y", "%2fprivate", "?secret=value", "#secret", "x\r\n", "x\"", "x y",
            "x" + "12345678901234567890"})
    void trackingCodeCannotEscapeItsSinglePathSegment(String code) {
        assertThat(sender().send(new RepairReadyEmailTransport.Request(RECIPIENT, code), () -> true)).isEqualTo(PRE_SEND_FAILURE);
        verifyNoInteractions(provider, mail);
    }

    @ParameterizedTest @NullAndEmptySource
    @ValueSource(strings = {"one@synthetic.invalid,two@synthetic.invalid", "Group:one@synthetic.invalid;",
            "one@synthetic.invalid\r\nBcc:other@synthetic.invalid", "invalid"})
    void unsafeSenderHeadersCannotResolveTheProvider(String from) {
        assertThat(sender(from, ORIGIN, true, true, true, "false").send(request(), () -> true)).isEqualTo(PRE_SEND_FAILURE);
        verifyNoInteractions(provider, mail);
    }

    @Test void aMissingRequestFailsBeforeProviderResolution() {
        assertThat(sender().send(null, () -> true)).isEqualTo(PRE_SEND_FAILURE);
        verifyNoInteractions(provider, mail);
    }

    @Test void missingProviderIsKnownBeforeSend() {
        assertThat(sender().send(request(), () -> true)).isEqualTo(PRE_SEND_FAILURE);
        verify(provider).getIfAvailable();
        verifyNoInteractions(mail);
    }

    @ParameterizedTest @ValueSource(strings = {"RESOLVE", "MIME"})
    void exceptionsBeforeTheSendBoundaryRemainPreSendFailures(String stage) {
        var sensitive = new IllegalStateException("private-provider-credential " + RECIPIENT + " " + CODE);
        if ("RESOLVE".equals(stage)) when(provider.getIfAvailable()).thenThrow(sensitive);
        else {
            when(provider.getIfAvailable()).thenReturn(mail);
            when(mail.createMimeMessage()).thenThrow(sensitive);
        }
        assertThat(sender().send(request(), () -> true)).isEqualTo(PRE_SEND_FAILURE);
        verify(mail, never()).send(any(MimeMessage.class));
    }

    @Test void anExceptionAfterApparentAcceptanceIsUncertainAndNeverRetriedInsideTheAdapter() {
        wire();
        AtomicInteger accepted = new AtomicInteger();
        doAnswer(invocation -> {
            accepted.incrementAndGet();
            throw new MailSendException("private-provider-credential " + RECIPIENT + " " + CODE);
        }).when(mail).send(any(MimeMessage.class));
        assertThat(sender().send(request(), () -> true)).isEqualTo(UNCERTAIN);
        assertThat(accepted).hasValue(1);
        verify(mail, times(1)).send(any(MimeMessage.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {ORIGIN, ORIGIN + "/", "http://localhost:5173", "http://127.0.0.1:5173", "http://[::1]:5173"})
    void acceptedMessagesContainOnlyTwoUtf8AlternativesWithTheExistingTrackingLink(String origin) throws Exception {
        MimeMessage message = wire();
        assertThat(sender(FROM, origin, true, true, true, "false").send(request(), () -> true)).isEqualTo(ACCEPTED);
        verify(mail, times(1)).send(message);
        var bytes = new ByteArrayOutputStream();
        message.writeTo(bytes);
        var serialized = new MimeMessage(Session.getInstance(new Properties()), new ByteArrayInputStream(bytes.toByteArray()));
        assertThat(((InternetAddress) serialized.getFrom()[0]).getAddress()).isEqualTo("no-reply@synthetic.invalid");
        assertThat(serialized.getRecipients(Message.RecipientType.TO)).hasSize(1);
        assertThat(((InternetAddress) serialized.getRecipients(Message.RecipientType.TO)[0]).getAddress()).isEqualTo(RECIPIENT);
        assertThat(serialized.getRecipients(Message.RecipientType.CC)).isNull();
        assertThat(serialized.getRecipients(Message.RecipientType.BCC)).isNull();
        assertThat(serialized.getSubject()).isEqualTo("Reparación completada · OrdenFix");
        assertThat(new ContentType(serialized.getContentType()).getBaseType()).isEqualTo("multipart/alternative");
        var alternatives = (MimeMultipart) serialized.getContent();
        assertThat(alternatives.getCount()).isEqualTo(2);
        String link = origin.replaceFirst("/$", "") + "/seguimiento/" + CODE;
        var expected = RepairReadyEmailTemplate.completed(link);
        for (int i = 0; i < 2; i++) {
            var part = alternatives.getBodyPart(i);
            var type = new ContentType(part.getContentType());
            assertThat(type.getBaseType()).isEqualTo(i == 0 ? "text/plain" : "text/html");
            assertThat(type.getParameter("charset")).isEqualToIgnoringCase("UTF-8");
            // SMTP MIME serialization canonicalizes LF to CRLF; compare all logical body bytes.
            assertThat(((String) part.getContent()).replace("\r\n", "\n"))
                    .isEqualTo(i == 0 ? expected.plainText() : expected.html());
            assertThat(part.getDisposition()).isNull();
            assertThat(part.getFileName()).isNull();
        }
    }

    @Test void failuresDoNotLogTheRecipientBearerLinkOrProviderCause() {
        var logger = (Logger) LoggerFactory.getLogger(SmtpRepairReadyEmailTransport.class);
        var events = new ListAppender<ILoggingEvent>();
        events.setContext(logger.getLoggerContext());
        events.start();
        logger.addAppender(events);
        try {
            wire();
            doThrow(new MailSendException("private-provider-credential " + RECIPIENT + " " + CODE))
                    .when(mail).send(any(MimeMessage.class));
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

    private MimeMessage wire() {
        var message = new MimeMessage(Session.getInstance(new Properties()));
        when(provider.getIfAvailable()).thenReturn(mail);
        when(mail.createMimeMessage()).thenReturn(message);
        return message;
    }

    private SmtpRepairReadyEmailTransport sender() { return sender(FROM, ORIGIN, true, true, true, "false"); }
    private SmtpRepairReadyEmailTransport sender(String from, String origin, boolean capture,
            boolean enabled, boolean delivery, String quarantine) {
        return new SmtpRepairReadyEmailTransport(provider, from, origin, capture, enabled, delivery, quarantine, admitting());
    }
    private RepairReadyEmailTransport.Request request() { return new RepairReadyEmailTransport.Request(RECIPIENT, CODE); }
}
