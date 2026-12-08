package com.leonardorozza.mvgrreparacionesbackend.service.email;

import com.leonardorozza.mvgrreparacionesbackend.persistence.projection.AccountSessionSnapshot;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoAuthToken;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.AuthTokenRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.AccountResetTokenIssuer;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.AccountVerificationTokenIssuer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.*;
import java.sql.Connection;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Opt-in, owned PostgreSQL only: no Testcontainers, ambient DB configuration or real provider requests. */
@EnabledIfSystemProperty(named = "ordenfix.mail.guard.postgres.fixture", matches = ".+")
class EmailDeliveryGuardPostgresIT {
    private static DriverManagerDataSource source;
    private static JdbcTemplate jdbc;
    private static DataSourceTransactionManager manager;
    private static final Instant NOW = Instant.parse("2026-10-20T12:00:00Z");

    @BeforeAll static void ownedDatabase() throws Exception {
        Path file = Path.of(System.getProperty("ordenfix.mail.guard.postgres.fixture")).toRealPath();
        assertThat(file.toString()).startsWith("/private/tmp/ordenfix-mail-guardrails-pg.").endsWith("/jdbc.properties");
        var properties = new Properties();
        try (var input = Files.newInputStream(file)) { properties.load(input); }
        String url = properties.getProperty("jdbc.url");
        assertThat(url).startsWith("jdbc:postgresql://127.0.0.1:");
        source = new DriverManagerDataSource(url, properties.getProperty("jdbc.username"), properties.getProperty("jdbc.password"));
        jdbc = new JdbcTemplate(source);
        manager = new DataSourceTransactionManager(source);
    }
    @BeforeEach void resetOwnedAdmissionTables() {
        jdbc.execute("DROP TABLE IF EXISTS public.email_send_recipient_cooldown");
        jdbc.execute("DROP TABLE IF EXISTS public.email_send_daily_budget");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V44__email_delivery_guardrails.sql")).execute(source);
    }
    private EmailDeliveryGuard guard(int budget, Instant instant) {
        return new EmailDeliveryGuard(jdbc, manager, new SimpleMeterRegistry(), true, budget, 60, Clock.fixed(instant, ZoneOffset.UTC));
    }
    private int charged() { return jdbc.queryForObject("SELECT COALESCE(SUM(attempt_count),0)::integer FROM public.email_send_daily_budget", Integer.class); }

    @Test void concurrentInstancesAndRestartShareExactlyEightyReservations() throws Exception {
        var first = guard(80, NOW); var second = guard(80, NOW);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            var work = new ArrayList<Callable<EmailDeliveryGuard.Admission>>();
            for (int n = 0; n < 100; n++) {
                int index = n;
                work.add(() -> (index % 2 == 0 ? first : second).reserve("owner" + index + "@example.test", EmailDeliveryGuard.Channel.ACCOUNT));
            }
            long admitted = 0; long denied = 0;
            for (var future : pool.invokeAll(work)) {
                var result = future.get(15, TimeUnit.SECONDS);
                if (result.admitted()) admitted++;
                else { assertThat(result.reason()).isEqualTo(EmailDeliveryGuard.Reason.DAILY_LIMIT); denied++; }
            }
            assertThat(admitted).isEqualTo(80); assertThat(denied).isEqualTo(20); assertThat(charged()).isEqualTo(80);
            assertThat(guard(80, NOW).reserve("restart@example.test", EmailDeliveryGuard.Channel.CLOSURE).reason())
                    .isEqualTo(EmailDeliveryGuard.Reason.DAILY_LIMIT);
        } finally { pool.shutdownNow(); }
    }

    @Test void normalizedRecipientIsSharedAndSixtySecondBoundaryIsExact() {
        assertThat(guard(80, NOW).reserve(" Owner@EXAMPLE.test ", EmailDeliveryGuard.Channel.ACCOUNT).admitted()).isTrue();
        assertThat(guard(80, NOW.plusSeconds(59)).reserve("owner@example.test", EmailDeliveryGuard.Channel.REPAIR).reason())
                .isEqualTo(EmailDeliveryGuard.Reason.COOLDOWN);
        assertThat(guard(80, NOW.plusSeconds(60)).reserve("owner@example.test", EmailDeliveryGuard.Channel.CLOSURE).admitted()).isTrue();
        assertThat(charged()).isEqualTo(2);
    }

    @Test void concurrentRecipientRequestsReserveOnlyOnce() throws Exception {
        var first = guard(80, NOW); var second = guard(80, NOW);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            var work = new ArrayList<Callable<EmailDeliveryGuard.Admission>>();
            for (int n = 0; n < 24; n++) {
                int index = n;
                work.add(() -> (index % 2 == 0 ? first : second).reserve(index % 2 == 0 ? "OWNER@example.test" : "owner@example.test", EmailDeliveryGuard.Channel.ACCOUNT));
            }
            int admitted = 0;
            for (var future : pool.invokeAll(work)) { if (future.get().admitted()) admitted++; }
            assertThat(admitted).isEqualTo(1); assertThat(charged()).isEqualTo(1);
        } finally { pool.shutdownNow(); }
    }

    @Test void utcRolloverRestoresBudgetButNotRecipientCooldown() {
        Instant before = Instant.parse("2026-10-20T23:59:30Z");
        assertThat(guard(1, before).reserve("owner@example.test", EmailDeliveryGuard.Channel.ACCOUNT).admitted()).isTrue();
        assertThat(guard(1, before.plusSeconds(45)).reserve("owner@example.test", EmailDeliveryGuard.Channel.REPAIR).reason()).isEqualTo(EmailDeliveryGuard.Reason.COOLDOWN);
        assertThat(guard(1, before.plusSeconds(45)).reserve("other@example.test", EmailDeliveryGuard.Channel.CLOSURE).admitted()).isTrue();
        assertThat(charged()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM public.email_send_daily_budget", Integer.class)).isEqualTo(2);
    }

    @Test void disabledMailAndAmbientTransactionsNeverConsumeBudget() {
        var disabled = new EmailDeliveryGuard(jdbc, manager, new SimpleMeterRegistry(), false, 80, 60);
        assertThat(disabled.reserve("owner@example.test", EmailDeliveryGuard.Channel.ACCOUNT).reason()).isEqualTo(EmailDeliveryGuard.Reason.DISABLED);
        var enabled = guard(80, NOW);
        new TransactionTemplate(manager).executeWithoutResult(status -> assertThat(enabled.reserve("owner@example.test", EmailDeliveryGuard.Channel.ACCOUNT).reason())
                .isEqualTo(EmailDeliveryGuard.Reason.UNAVAILABLE));
        assertThat(charged()).isZero();
    }

    @Test void permitIsSingleUseBoundToOwnerAndRecipientAndNeverAllowsSmtpInsideTransaction() {
        var enabled = guard(80, NOW); var permit = enabled.reserve("owner@example.test", EmailDeliveryGuard.Channel.ACCOUNT).permit();
        assertThat(enabled.consume(permit, "other@example.test")).isFalse();
        assertThat(guard(80, NOW).consume(permit, "owner@example.test")).isFalse();
        new TransactionTemplate(manager).executeWithoutResult(status -> assertThat(enabled.consume(permit, "owner@example.test")).isFalse());
        assertThat(enabled.consume(permit, "OWNER@example.test")).isTrue();
        assertThat(enabled.consume(permit, "owner@example.test")).isFalse();
    }

    @Test void actualHttpsFailureConsumesOnceAndAdmissionIsCommittedBeforeHttps() throws Exception {
        var enabled = guard(80, NOW); var transport = mock(ResendEmailClient.class);
        ObjectProvider<ResendEmailClient> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(transport);
        when(transport.prepare(any())).thenReturn(mock(ResendEmailClient.Prepared.class));
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(charged()).isEqualTo(1);
            try (Connection independent = source.getConnection(); var statement = independent.createStatement()) {
                statement.executeQuery("SELECT attempt_count FROM public.email_send_daily_budget FOR UPDATE NOWAIT").close();
            }
            throw new IllegalStateException("synthetic HTTPS failure");
        }).when(transport).send(any(ResendEmailClient.Prepared.class));
        var sender = new ResendEmailSender(provider, true, "noreply@example.test", enabled);
        sender.enviar("owner@example.test", "Account", "text", "<p>text</p>");
        sender.enviar("owner@example.test", "Account", "text", "<p>text</p>");
        verify(transport, times(1)).send(any(ResendEmailClient.Prepared.class));
        assertThat(charged()).isEqualTo(1);
    }

    @Test void uncertainCommitReturnsNoPermitAndDoesNotRefundItsDurableCharge() {
        PlatformTransactionManager uncertain = new PlatformTransactionManager() {
            public TransactionStatus getTransaction(TransactionDefinition definition) { return manager.getTransaction(definition); }
            public void commit(TransactionStatus status) { manager.commit(status); throw new TransactionSystemException("synthetic uncertain commit"); }
            public void rollback(TransactionStatus status) { manager.rollback(status); }
        };
        var enabled = new EmailDeliveryGuard(jdbc, uncertain, new SimpleMeterRegistry(), true, 80, 60, Clock.fixed(NOW, ZoneOffset.UTC));
        var denied = enabled.reserve("owner@example.test", EmailDeliveryGuard.Channel.ACCOUNT);
        assertThat(denied.reason()).isEqualTo(EmailDeliveryGuard.Reason.UNAVAILABLE); assertThat(denied.permit()).isNull();
        assertThat(charged()).isEqualTo(1);
        assertThat(guard(80, NOW).reserve("owner@example.test", EmailDeliveryGuard.Channel.ACCOUNT).reason()).isEqualTo(EmailDeliveryGuard.Reason.COOLDOWN);
    }

    @Test void databaseFailureReturnsNoPermit() {
        jdbc.execute("DROP TABLE public.email_send_daily_budget");
        var result = guard(80, NOW).reserve("owner@example.test", EmailDeliveryGuard.Channel.ACCOUNT);
        assertThat(result.reason()).isEqualTo(EmailDeliveryGuard.Reason.UNAVAILABLE); assertThat(result.permit()).isNull();
    }

    @Test void deniedVerificationAndResetCannotReplacePreviousTokens() {
        var enabled = guard(80, NOW);
        assertThat(enabled.reserve("owner@example.test", EmailDeliveryGuard.Channel.REPAIR).admitted()).isTrue();
        var users = mock(UserRepository.class); var tokens = mock(AuthTokenRepository.class);
        var workshop = Taller.builder().id(19L).activo(true).build();
        var user = User.builder().id(7L).email("owner@example.test").username("Owner").active(true).emailVerificado(false).taller(workshop).build();
        when(users.findSessionSnapshotByIdAndTallerId(7L, 19L)).thenReturn(Optional.of(AccountSessionSnapshot.fromUser(user)));
        when(users.findByEmail("owner@example.test")).thenReturn(Optional.of(user));
        var verification = new AccountVerificationTokenIssuer(users, tokens, 48, enabled, manager);
        var reset = new AccountResetTokenIssuer(users, tokens, 1, enabled, manager);
        assertThat(verification.issue(7L, 19L)).isEmpty(); assertThat(reset.issue("owner@example.test")).isEmpty();
        verifyNoInteractions(tokens); assertThat(charged()).isEqualTo(1);
    }
}
