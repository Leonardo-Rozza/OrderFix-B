package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.persistence.projection.AccountSessionSnapshot;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.AuthToken;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.AuthTokenRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryGuard;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.HtmlUtils;

import java.util.Optional;
import java.util.regex.Pattern;

import static com.leonardorozza.mvgrreparacionesbackend.support.EmailDeliveryTestFixtures.admitting;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** Real Spring suspension/commit callbacks; repositories and the two resource managers are doubles. */
class CuentaResetSchedulingTest {
    private static final String RECIPIENT = "private-recipient@synthetic.invalid";
    private static final String URL = "https://app.synthetic.invalid";
    private static final String NAME = "Nombre original";
    private final UserRepository users = mock(UserRepository.class);
    private final AuthTokenRepository tokens = mock(AuthTokenRepository.class);
    private final EmailSender sender = mock(EmailSender.class);
    private final AccountVerificationNotifier notifier = mock(AccountVerificationNotifier.class);
    private final EmailDeliveryGuard guard = admitting();
    private final ObservedTransactionManager manager = new ObservedTransactionManager();
    private final ObservedTransactionManager issuerManager = new ObservedTransactionManager();
    private final TransactionTemplate transaction = new TransactionTemplate(manager);
    private CuentaService cuenta;
    private Logger accountLogger;
    private Logger resetLogger;
    private Level previousAccountLevel;
    private Level previousResetLevel;
    private ListAppender<ILoggingEvent> events;

    @BeforeEach void configureServiceAndObserveOnlyItsLoggers() {
        configureOrigin(URL);
        accountLogger = (Logger) LoggerFactory.getLogger(CuentaService.class);
        resetLogger = (Logger) LoggerFactory.getLogger(AccountResetNotifier.class);
        previousAccountLevel = accountLogger.getLevel();
        previousResetLevel = resetLogger.getLevel();
        events = new ListAppender<>();
        events.setContext(accountLogger.getLoggerContext());
        events.start();
        accountLogger.setLevel(Level.INFO);
        resetLogger.setLevel(Level.INFO);
        accountLogger.addAppender(events);
        resetLogger.addAppender(events);
    }

    @AfterEach void releaseState() {
        accountLogger.detachAppender(events);
        resetLogger.detachAppender(events);
        events.stop();
        accountLogger.setLevel(previousAccountLevel);
        resetLogger.setLevel(previousResetLevel);
        if (TransactionSynchronizationManager.isSynchronizationActive()) TransactionSynchronizationManager.clearSynchronization();
        TransactionSynchronizationManager.clear();
    }

    @Test void sendsOnlyAfterTheCallerAndIndependentIssuerCommitWithoutAnAmbientTransaction() {
        givenAccount(account(NAME));
        doAnswer(invocation -> {
            assertThat(manager.commits).isEqualTo(1);
            assertThat(issuerManager.commits).isEqualTo(1);
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return null;
        }).when(sender).enviarReservado(any(EmailDeliveryGuard.Permit.class), anyString(), anyString(), anyString(), anyString());

        transaction.executeWithoutResult(status -> {
            cuenta.olvidePassword(RECIPIENT);
            verifyNoInteractions(sender);
            assertThat(manager.commits).isZero();
            assertThat(issuerManager.commits).isZero();
            verifyNoInteractions(tokens);
        });

        String html = capturedHtml();
        assertThat(html).contains("Hola " + NAME + ",</p>", "vence en 2 horas", URL + "/reset-password?token=");
        assertThat(manager.commits).isEqualTo(1);
        assertThat(manager.rollbacks).isZero();
        assertThat(issuerManager.commits).isEqualTo(1);
        assertThat(issuerManager.rollbacks).isZero();
        verifyNoMoreInteractions(sender);
        verifyNoInteractions(notifier);
    }

    @Test void escapesTheDisplayNameAndKeepsTheCanonicalResetLinkInBothHtmlPositions() {
        String name = "<img src=x> & \"Nombre\"";
        givenAccount(account(name));
        transaction.executeWithoutResult(status -> cuenta.olvidePassword(RECIPIENT));
        String html = capturedHtml();
        var token = Pattern.compile("token=([A-Za-z0-9_-]+)").matcher(html);
        assertThat(token.find()).isTrue();
        String link = HtmlUtils.htmlEscape(URL + "/reset-password?token=" + token.group(1));
        assertThat(html).contains("Hola " + HtmlUtils.htmlEscape(name) + ",</p>", "href=\"" + link + "\"", ">" + link + "</a>")
                .doesNotContain(name);
    }

    @Test void callerRollbackNeverReservesOrSendsAnUncommittedResetLink() {
        givenAccount(account(NAME));
        transaction.executeWithoutResult(status -> {
            cuenta.olvidePassword(RECIPIENT);
            verifyNoInteractions(sender);
            status.setRollbackOnly();
        });
        assertThat(manager.rollbacks).isEqualTo(1);
        assertThat(manager.commits).isZero();
        assertThat(issuerManager.commits).isZero();
        verifyNoInteractions(tokens, sender, notifier);
        verify(guard, never()).reserve(anyString(), any());
    }

    @Test void callerCommitFailureNeverReservesOrSendsTheUnconfirmedResetLink() {
        givenAccount(account(NAME));
        manager.failCommit = true;
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> cuenta.olvidePassword(RECIPIENT)))
                .isInstanceOf(TransactionSystemException.class);
        assertThat(manager.commits).isZero();
        assertThat(issuerManager.commits).isZero();
        verifyNoInteractions(tokens, sender, notifier);
        verify(guard, never()).reserve(anyString(), any());
    }

    @Test void tokenPersistenceFailureRollsBackOnlyTheIssuerAndKeepsTheGenericResult() {
        givenAccount(account(NAME));
        when(tokens.save(any(AuthToken.class))).thenThrow(new IllegalStateException("synthetic persistence failure"));
        // The caller already committed before independent issuance: do not pretend it can roll back.
        assertThatCode(() -> transaction.executeWithoutResult(status -> cuenta.olvidePassword(RECIPIENT)))
                .doesNotThrowAnyException();
        assertThat(manager.commits).isEqualTo(1);
        assertThat(manager.rollbacks).isZero();
        assertThat(issuerManager.commits).isZero();
        assertThat(issuerManager.rollbacks).isEqualTo(1);
        verifyNoInteractions(sender, notifier);
        assertFixedWarning("TOKEN_ISSUANCE_FAILED");
    }

    @Test void uncertainIssuerCommitNeverSendsTheResetLinkOrBreaksTheGenericResponse() {
        givenAccount(account(NAME));
        issuerManager.failCommit = true;
        assertThatCode(() -> transaction.executeWithoutResult(status -> cuenta.olvidePassword(RECIPIENT)))
                .doesNotThrowAnyException();
        assertThat(manager.commits).isEqualTo(1);
        assertThat(issuerManager.commits).isZero();
        verifyNoInteractions(sender, notifier);
        assertFixedWarning("TOKEN_ISSUANCE_FAILED");
    }

    @Test void senderFailureAfterIssuerCommitDoesNotBreakTheGenericResponseOrReissueTheToken() {
        givenAccount(account(NAME));
        doAnswer(invocation -> {
            assertThat(manager.commits).isEqualTo(1);
            assertThat(issuerManager.commits).isEqualTo(1);
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            throw new IllegalStateException(RECIPIENT + invocation.getArgument(4));
        }).when(sender).enviarReservado(any(EmailDeliveryGuard.Permit.class), anyString(), anyString(), anyString(), anyString());
        assertThatCode(() -> transaction.executeWithoutResult(status -> cuenta.olvidePassword(RECIPIENT)))
                .doesNotThrowAnyException();
        verify(tokens, times(1)).save(any(AuthToken.class));
        verify(sender, times(1)).enviarReservado(any(EmailDeliveryGuard.Permit.class), eq(RECIPIENT), anyString(), anyString(), anyString());
        assertThat(manager.commits).isEqualTo(1);
        assertThat(manager.rollbacks).isZero();
        assertThat(issuerManager.commits).isEqualTo(1);
        assertFixedWarning("DELIVERY_FAILED");
    }

    @Test void withoutAnAmbientTransactionTheIndependentIssuerCommitsBeforeSmtp() {
        givenAccount(account(NAME));
        doAnswer(invocation -> {
            assertThat(issuerManager.commits).isEqualTo(1);
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return null;
        }).when(sender).enviarReservado(any(EmailDeliveryGuard.Permit.class), anyString(), anyString(), anyString(), anyString());
        assertThatCode(() -> cuenta.olvidePassword(RECIPIENT)).doesNotThrowAnyException();
        verify(sender, times(1)).enviarReservado(any(EmailDeliveryGuard.Permit.class), eq(RECIPIENT), anyString(), anyString(), anyString());
        assertThat(manager.commits).isZero();
        assertThat(issuerManager.commits).isEqualTo(1);
    }

    @Test void anActiveTransactionWithoutCommitCallbacksNeverReservesOrSends() {
        givenAccount(account(NAME));
        TransactionSynchronizationManager.setActualTransactionActive(true);
        assertThatCode(() -> cuenta.olvidePassword(RECIPIENT)).doesNotThrowAnyException();
        verifyNoInteractions(tokens, sender, notifier);
        verify(guard, never()).reserve(anyString(), any());
        assertThat(issuerManager.commits).isZero();
        assertFixedWarning("COMMIT_CALLBACK_UNAVAILABLE");
    }

    @ParameterizedTest @ValueSource(strings = {"absent", "inactive"})
    void unknownOrInactiveAccountStillDoesNoTokenOrDeliveryWork(String state) {
        User user = account(NAME);
        user.setActive(false);
        when(users.findByEmail(RECIPIENT)).thenReturn(state.equals("absent") ? Optional.empty() : Optional.of(user));
        assertThatCode(() -> transaction.executeWithoutResult(status -> cuenta.olvidePassword(RECIPIENT)))
                .doesNotThrowAnyException();
        verifyNoInteractions(tokens, sender, notifier);
        verify(guard, never()).reserve(anyString(), any());
        assertThat(manager.commits).isEqualTo(1);
        assertThat(issuerManager.commits).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://synthetic.invalid/", "http://localhost:5173/", "http://127.0.0.1:5173/", "http://[::1]:5173/"})
    void finalOriginSlashProducesTheExistingCanonicalResetRouteAfterCommit(String origin) {
        configureOrigin(origin);
        givenAccount(account(NAME));
        transaction.executeWithoutResult(status -> cuenta.olvidePassword(RECIPIENT));
        String html = capturedHtml();
        String route = origin.substring(0, origin.length() - 1) + "/reset-password?token=";
        assertThat(html).contains(route).doesNotContain("//reset-password");
        assertThat(manager.commits).isEqualTo(1);
        assertThat(manager.rollbacks).isZero();
        assertThat(issuerManager.commits).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "http://private-origin.invalid", "//private-origin.invalid", "https://private-origin.invalid/path",
            "https://private-origin.invalid?private=value", "https://private-origin.invalid#private", "https://private:credential@synthetic.invalid",
            "https://private-origin.invalid:0", "https://private-origin.invalid:65536", "https://private-origin.invalid:-1",
            "https://private-origin.invalid/\r\nprivate", "https://", "https:private-origin.invalid"})
    void invalidOriginPreservesTheGenericResultAndIssuerCommitWithoutDelivery(String origin) {
        configureOrigin(origin);
        givenAccount(account(NAME));
        assertThatCode(() -> transaction.executeWithoutResult(status -> {
            cuenta.olvidePassword(RECIPIENT);
            // Delivery validation now occurs after the caller commits, not during its transaction.
            assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
        })).doesNotThrowAnyException();
        verify(tokens, times(1)).save(any(AuthToken.class));
        verifyNoInteractions(sender, notifier);
        assertThat(manager.commits).isEqualTo(1);
        assertThat(manager.rollbacks).isZero();
        assertThat(issuerManager.commits).isEqualTo(1);
        assertFixedWarning("INVALID_ACCOUNT_LINK");
    }

    private void configureOrigin(String origin) {
        var issuer = new AccountResetTokenIssuer(users, tokens, 2, guard, issuerManager);
        var target = new AccountResetNotifier(issuer, sender, origin);
        var interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(manager);
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice(interceptor);
        var reset = (AccountResetNotifier) factory.getProxy();
        cuenta = new CuentaService(users, tokens, mock(PasswordEncoder.class), sender, notifier,
                mock(UserSecurityStateLock.class), reset);
    }

    private void givenAccount(User user) {
        when(users.findByEmail(RECIPIENT)).thenReturn(Optional.of(user));
        when(users.findSessionSnapshotByIdAndTallerId(41L, 72L)).thenReturn(Optional.of(AccountSessionSnapshot.fromUser(user)));
    }
    private String capturedHtml() {
        var html = ArgumentCaptor.forClass(String.class);
        var text = ArgumentCaptor.forClass(String.class);
        verify(sender).enviarReservado(any(EmailDeliveryGuard.Permit.class), eq(RECIPIENT),
                eq("Restablecer tu contraseña de OrdenFix"), text.capture(), html.capture());
        assertThat(text.getValue()).contains("Crear nueva contraseña", "vence en 2 horas", "Tu contraseña sigue igual.");
        return html.getValue();
    }
    private void assertFixedWarning(String category) {
        assertThat(events.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).isEqualTo("Recuperación de contraseña omitida: " + category + ".")
                    .doesNotContain(RECIPIENT, NAME, URL, "token=");
            assertThat(event.getArgumentArray()).isNullOrEmpty();
            assertThat(event.getThrowableProxy()).isNull();
            assertThat(event.getKeyValuePairs()).isNullOrEmpty();
        });
    }
    private static User account(String name) {
        return User.builder().id(41L).email(RECIPIENT).username(name).active(true)
                .taller(Taller.builder().id(72L).activo(true).build()).build();
    }
    private static final class ObservedTransactionManager extends AbstractPlatformTransactionManager {
        private int commits;
        private int rollbacks;
        private boolean failCommit;
        @Override protected Object doGetTransaction() { return new Object(); }
        @Override protected boolean isExistingTransaction(Object transaction) {
            return TransactionSynchronizationManager.isActualTransactionActive();
        }
        @Override protected Object doSuspend(Object transaction) { return new Object(); }
        @Override protected void doResume(Object transaction, Object suspendedResources) { }
        @Override protected void doBegin(Object transaction, TransactionDefinition definition) { }
        @Override protected void doCommit(DefaultTransactionStatus status) {
            if (failCommit) throw new TransactionSystemException("synthetic commit failure");
            commits++;
        }
        @Override protected void doRollback(DefaultTransactionStatus status) { rollbacks++; }
    }
}
