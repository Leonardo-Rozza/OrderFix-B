package com.leonardorozza.mvgrreparacionesbackend.service.email;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.beans.factory.ObjectProvider;

import java.util.ArrayList;
import java.util.List;

import static com.leonardorozza.mvgrreparacionesbackend.support.EmailDeliveryTestFixtures.admitting;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.*;

/** Adapter contract and failure boundaries; the shared-client suite independently verifies the JSON wire. */
class ResendEmailSenderTest {
    private static final String RECIPIENT = "private-recipient@synthetic.invalid";
    private static final String FROM = "OrdenFix <no-reply@synthetic.invalid>";
    private static final String SUBJECT = "Restablecé tu contraseña";
    private static final String TOKEN = "private-reset-token";
    private static final String BODY = "<p>Hola, José &amp; Ana.</p><a href=\"https://synthetic.invalid/?token=" + TOKEN + "\">Continuar</a>";
    private static final String TEXT = "Hola, José & Ana.\r\nContinuar: https://synthetic.invalid/?token=" + TOKEN;
    private static final String PROVIDER_DETAIL = "private-provider-credential";

    @SuppressWarnings("unchecked")
    private final ObjectProvider<ResendEmailClient> provider = mock(ObjectProvider.class);
    private final ResendEmailClient client = mock(ResendEmailClient.class);
    private final ResendEmailClient validator = new ResendEmailClient("re_synthetic_private_key");
    private Logger logger;
    private Level previousLevel;
    private ListAppender<ILoggingEvent> events;

    @BeforeEach void observeOnlyTheAdapterLogger() {
        logger = (Logger) LoggerFactory.getLogger(ResendEmailSender.class);
        previousLevel = logger.getLevel();
        events = new ListAppender<>();
        events.setContext(logger.getLoggerContext());
        events.start();
        logger.setLevel(Level.INFO);
        logger.addAppender(events);
    }

    @AfterEach void releaseTheObserver() {
        logger.detachAppender(events);
        events.stop();
        logger.setLevel(previousLevel);
        validator.close();
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void disabledSenderDoesNotResolveHttpsOrExposeDeliveryData(boolean alternatives) {
        send(new ResendEmailSender(provider, false, FROM, admitting()), alternatives);
        verifyNoInteractions(provider, client);
        assertThat(events.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.INFO);
            assertThat(event.getFormattedMessage()).isEqualTo("Email transaccional omitido: mail.enabled=false.");
        });
        assertSanitizedLogs();
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void missingHttpsClientKeepsTheCallerSuccessful(boolean alternatives) {
        assertThatCode(() -> send(sender(), alternatives)).doesNotThrowAnyException();
        verify(provider).getIfAvailable();
        verifyNoInteractions(client);
        assertThat(events.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).isEqualTo("Email transaccional omitido: HTTPS no configurado.");
        });
        assertSanitizedLogs();
    }

    @Test void sendsOneHtmlMessageWithTheConfiguredFromAndOriginalUnicodeContent() {
        wire();
        sender().enviar(RECIPIENT, SUBJECT, BODY);
        assertSentMessage(null);
        assertAcceptedLog();
    }

    @ParameterizedTest @CsvSource({
            "provider,false", "preparation,false", "send,false",
            "provider,true", "preparation,true", "send,true"
    })
    void httpsFailuresNeverEscapeOrLogProviderMessages(String phase, boolean alternatives) {
        String sensitive = PROVIDER_DETAIL + RECIPIENT + SUBJECT + TEXT + BODY;
        if (phase.equals("provider")) {
            when(provider.getIfAvailable()).thenThrow(new BeanCreationException(sensitive));
        } else {
            wire();
            if (phase.equals("preparation")) {
                doThrow(new IllegalStateException(sensitive)).when(client).prepare(any());
            } else {
                when(client.send(any())).thenThrow(new IllegalStateException(sensitive));
            }
        }

        assertThatCode(() -> send(sender(), alternatives)).doesNotThrowAnyException();
        verify(provider).getIfAvailable();
        if (phase.equals("provider")) verifyNoInteractions(client);
        else if (phase.equals("preparation")) verify(client, never()).send(any());
        else verify(client, times(1)).send(any());
        String category = phase.equals("provider") ? "BeanCreationException" : "IllegalStateException";
        assertThat(events.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getFormattedMessage()).isEqualTo("No se pudo enviar el email transaccional (" + category + ").");
            assertThat(event.getArgumentArray()).containsExactly(category);
        });
        assertSanitizedLogs();
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void invalidFromDoesNotSendOrExposeTheAddressInLogs(boolean alternatives) {
        wire();
        assertThatCode(() -> send(new ResendEmailSender(provider, true, "invalid@@synthetic.invalid", admitting()), alternatives))
                .doesNotThrowAnyException();
        verify(client, never()).send(any());
        assertThat(events.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getFormattedMessage()).doesNotContain("invalid@@synthetic.invalid")
                    .isEqualTo("No se pudo enviar el email transaccional (remitente inválido).");
        });
        assertSanitizedLogs();
    }

    @Test void quotedFromFromTheDeploymentEnvironmentIsReportedAsInvalidSender() {
        wire();
        send(new ResendEmailSender(provider, true, "\"OrdenFix <no-reply@synthetic.invalid>\"", admitting()), true);
        assertThat(events.list).singleElement().satisfies(event ->
                assertThat(event.getFormattedMessage())
                        .isEqualTo("No se pudo enviar el email transaccional (remitente inválido)."));
        assertSanitizedLogs();
    }

    @ParameterizedTest @CsvSource({"MESSAGE,mensaje ausente", "SUBJECT,asunto inválido", "BODY,contenido inválido"})
    void messageSubjectAndBodyReasonsAreLoggedWithoutContent(ResendEmailClient.Reason reason, String label) {
        wire();
        doThrow(new ResendEmailClient.InvalidMessageException(reason)).when(client).prepare(any());
        send(sender(), true);
        assertThat(events.list).singleElement().satisfies(event ->
                assertThat(event.getFormattedMessage())
                        .isEqualTo("No se pudo enviar el email transaccional (" + label + ")."));
        assertSanitizedLogs();
    }

    @Test void sendsExactlyTheOriginalPlainTextAndHtmlAlternatives() {
        wire();
        sender().enviar(RECIPIENT, SUBJECT, TEXT, BODY);
        assertSentMessage(TEXT);
        assertAcceptedLog();
    }

    @Test void defaultAlternativeOverloadPreservesTheExistingHtmlSenderContract() {
        List<List<String>> delivered = new ArrayList<>();
        EmailSender legacy = (para, asunto, cuerpoHtml) -> delivered.add(List.of(para, asunto, cuerpoHtml));
        legacy.enviar(RECIPIENT, SUBJECT, TEXT, BODY);
        assertThat(delivered).containsExactly(List.of(RECIPIENT, SUBJECT, BODY));
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void invalidRecipientDoesNotSendOrExposeTheAddressInLogs(boolean alternatives) {
        wire();
        assertThatCode(() -> {
            if (alternatives) sender().enviar("invalid@@synthetic.invalid", SUBJECT, TEXT, BODY);
            else sender().enviar("invalid@@synthetic.invalid", SUBJECT, BODY);
        }).doesNotThrowAnyException();
        verify(client, never()).send(any());
        assertThat(events.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getFormattedMessage()).doesNotContain("invalid@@synthetic.invalid")
                    .isEqualTo("No se pudo enviar el email transaccional (destinatario inválido).");
        });
        assertSanitizedLogs();
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void unaccreditedAcceptanceNeverLooksLikeSuccessfulDeliveryOrRetries(boolean alternatives) {
        wire();
        when(client.send(any())).thenReturn(ResendEmailClient.Result.UNCERTAIN);
        send(sender(), alternatives);
        verify(client, times(1)).send(any());
        assertThat(events.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).isEqualTo("No se pudo acreditar el envío del email transaccional.");
        });
        assertSanitizedLogs();
    }

    private void wire() {
        when(provider.getIfAvailable()).thenReturn(client);
        when(client.prepare(any())).thenAnswer(call -> validator.prepare(call.getArgument(0)));
        when(client.send(any())).thenReturn(ResendEmailClient.Result.ACCEPTED);
    }

    private void assertSentMessage(String text) {
        var sent = ArgumentCaptor.forClass(ResendEmailClient.Message.class);
        verify(provider).getIfAvailable();
        verify(client).prepare(sent.capture());
        verify(client).send(any(ResendEmailClient.Prepared.class));
        assertThat(sent.getValue().from()).isEqualTo(FROM);
        assertThat(sent.getValue().recipient()).isEqualTo(RECIPIENT);
        assertThat(sent.getValue().subject()).isEqualTo(SUBJECT);
        assertThat(sent.getValue().text()).isEqualTo(text);
        assertThat(sent.getValue().html()).isEqualTo(BODY);
        verifyNoMoreInteractions(provider, client);
    }

    private void assertAcceptedLog() {
        assertThat(events.list).singleElement().satisfies(event ->
                assertThat(event.getFormattedMessage()).isEqualTo("Email transaccional aceptado por el proveedor."));
        assertSanitizedLogs();
    }

    private void send(ResendEmailSender sender, boolean alternatives) {
        if (alternatives) sender.enviar(RECIPIENT, SUBJECT, TEXT, BODY);
        else sender.enviar(RECIPIENT, SUBJECT, BODY);
    }

    private ResendEmailSender sender() { return new ResendEmailSender(provider, true, FROM, admitting()); }

    private void assertSanitizedLogs() {
        assertThat(events.list).allSatisfy(event -> {
            assertThat(event.getFormattedMessage()).doesNotContain(RECIPIENT, FROM, SUBJECT, TEXT, BODY, TOKEN, PROVIDER_DETAIL);
            assertThat(event.getThrowableProxy()).isNull();
            assertThat(event.getKeyValuePairs()).isNullOrEmpty();
        });
    }
}
