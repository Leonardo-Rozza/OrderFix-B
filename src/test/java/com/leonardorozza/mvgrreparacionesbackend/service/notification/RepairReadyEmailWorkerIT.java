package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;

import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureGate;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureStore;
import java.time.Clock;
import java.time.ZoneOffset;
import java.sql.Timestamp;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.datasource.AbstractDataSource;
import com.leonardorozza.mvgrreparacionesbackend.service.email.ResendEmailClient;
import org.springframework.transaction.support.TransactionTemplate;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import java.util.UUID;
import static com.leonardorozza.mvgrreparacionesbackend.support.EmailDeliveryTestFixtures.admitting;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Real PostgreSQL and committed delivery protocol; transport is always synthetic. */
@Testcontainers
class RepairReadyEmailWorkerIT {
    @Container static final PostgreSQLContainer PG = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("repair_email_worker").withUsername("fixture").withPassword("fixture-password")
            .withLabel("ordenfix.proof", "repair-ready-email-e2w");
    static DriverManagerDataSource source;
    static JdbcTemplate jdbc;
    static DataSourceTransactionManager manager;
    Fixture fixture;

    @BeforeAll static void database() {
        source = new DriverManagerDataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(source);
        manager = new DataSourceTransactionManager(source);
    }

    @BeforeEach void seed() {
        jdbc.execute("TRUNCATE TABLE reparacion_email_eventos");
        fixture = fixture();
    }

    @Test void committedClaimIsVisibleBeforeTransactionFreeTransportAndAcceptedAck() {
        var transport = mock(RepairReadyEmailTransport.class);
        when(transport.send(any(), any())).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            var committed = new JdbcTemplate(source);
            assertThat(committed.queryForObject("SELECT estado FROM reparacion_email_eventos WHERE id=?", String.class, fixture.event())).isEqualTo("EN_CURSO");
            assertThat(committed.queryForObject("SELECT attempt_count FROM reparacion_email_eventos WHERE id=?", Integer.class, fixture.event())).isEqualTo(1);
            assertThat(committed.queryForObject("SELECT lease_token FROM reparacion_email_eventos WHERE id=?", UUID.class, fixture.event())).isNotNull();
            RepairReadyEmailTransport.Permit permit = call.getArgument(1);
            assertThat(permit.allows()).isTrue();
            assertThat(permit.allows()).isTrue();
            return RepairReadyEmailTransport.Result.ACCEPTED;
        });
        assertThat(worker(store(manager), transport).runNext()).isTrue();
        assertThat(state()).isEqualTo("ACEPTADO");
        assertThat(jdbc.queryForObject("SELECT accepted_at IS NOT NULL AND lease_token IS NULL AND lease_until IS NULL FROM reparacion_email_eventos WHERE id=?", Boolean.class, fixture.event())).isTrue();
        assertThat(worker(store(manager), transport).runNext()).isFalse();
        verify(transport, times(1)).send(any(), any());
    }

    @ParameterizedTest @ValueSource(strings = {"EN_CURSO", "ACEPTADO"})
    void physicalCommitThenThrowNeverCausesBlindSendOrCompensatingAck(String committedState) {
        var failing = new CommitThenThrow(fixture.event(), committedState);
        failing.armed.set(true);
        var transactions = new DataSourceTransactionManager(failing);
        var transport = mock(RepairReadyEmailTransport.class);
        when(transport.send(any(), any())).thenReturn(RepairReadyEmailTransport.Result.ACCEPTED);
        boolean handled = worker(store(transactions), transport).runNext();
        assertThat(failing.failures.get()).isEqualTo(1);
        if (committedState.equals("EN_CURSO")) {
            assertThat(handled).isFalse();
            verifyNoInteractions(transport);
            assertThat(state()).isEqualTo("EN_CURSO");
            expire(fixture.event());
            assertThat(worker(store(manager), transport).runNext()).isFalse();
            assertThat(state()).isEqualTo("INCIERTO");
            verifyNoInteractions(transport);
        } else {
            assertThat(handled).isTrue();
            assertThat(state()).isEqualTo("ACEPTADO");
            assertThat(worker(store(manager), transport).runNext()).isFalse();
            verify(transport, times(1)).send(any(), any());
        }
    }

    @Test void unknownPermitCommitStopsBeforeResendEmailClientResolution() {
        var failing = new CommitThenThrow(fixture.event(), "EN_CURSO");
        var durable = store(new DataSourceTransactionManager(failing));
        ResendEmailClient client = mock(ResendEmailClient.class);
        ObjectProvider<ResendEmailClient> senderProvider = clientProvider(client);
        var https = https(senderProvider);
        RepairReadyEmailTransport transport = (request, permit) -> {
            failing.armed.set(true);
            return https.send(request, permit);
        };
        assertThat(worker(durable, transport).runNext()).isTrue();
        assertThat(failing.failures.get()).isEqualTo(1);
        verifyNoInteractions(senderProvider, client);
        assertThat(state()).isEqualTo("FALLO_PREVIO");
    }

    @ParameterizedTest @ValueSource(strings = {"email", "equipment", "tracking", "customer", "lease", "token", "state", "closed"})
    void currentRecipientEquipmentAndTrackingChangesDuringPreparationRefuseStaleRequest(String change) {
        ResendEmailClient client = mock(ResendEmailClient.class);
        when(client.prepare(any())).thenAnswer(call -> {
            switch (change) {
                case "email" -> jdbc.update("UPDATE clientes SET email=? WHERE id=?", UUID.randomUUID()+"@new.synthetic.invalid", fixture.customer());
                case "lease" -> expire(fixture.event());
                case "token" -> jdbc.update("UPDATE reparacion_email_eventos SET lease_token=? WHERE id=?", UUID.randomUUID(), fixture.event());
                case "state" -> jdbc.update("UPDATE reparaciones SET estado='EN_PROCESO' WHERE id=?", fixture.repair());
                case "closed" -> closeWorkshop();
                case "tracking" -> jdbc.update("UPDATE reparaciones SET codigo_seguimiento=? WHERE id=?", "NEW"+UUID.randomUUID().toString().replace("-", "").substring(0, 17), fixture.repair());
                default -> {
                    long customer = jdbc.queryForObject("INSERT INTO clientes(nombre,apellido,telefono,email,taller_id) VALUES('Other','Synthetic',?,?,?) RETURNING id", Long.class,
                            UUID.randomUUID().toString().substring(0, 18), UUID.randomUUID()+"@other.synthetic.invalid", fixture.workshop());
                    if (change.equals("customer")) jdbc.update("UPDATE equipos SET cliente_id=? WHERE id=?", customer, fixture.equipment());
                    else {
                        long equipment = jdbc.queryForObject("INSERT INTO equipos(marca,modelo,cliente_id,taller_id) VALUES('Other','Synthetic',?,?) RETURNING id", Long.class, customer, fixture.workshop());
                        jdbc.update("UPDATE reparaciones SET equipo_id=? WHERE id=?", equipment, fixture.repair());
                    }
                }
            }
            return mock(ResendEmailClient.Prepared.class);
        });
        assertThat(worker(store(manager), https(clientProvider(client))).runNext()).isTrue();
        verify(client, never()).send(any(ResendEmailClient.Prepared.class));
        if (change.equals("lease") || change.equals("token")) {
            assertThat(state()).isEqualTo("EN_CURSO");
            assertThat(worker(store(manager), https(clientProvider(client))).runNext()).isFalse();
            assertThat(state()).isEqualTo(change.equals("lease") ? "INCIERTO" : "EN_CURSO");
        } else assertThat(state()).isEqualTo("FALLO_PREVIO");
    }

    @Test void concurrentWorkersClaimOnlyOneLiveAttempt() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var transport = mock(RepairReadyEmailTransport.class);
        when(transport.send(any(), any())).thenAnswer(call -> {
            entered.countDown();
            assertThat(release.await(4, TimeUnit.SECONDS)).isTrue();
            return RepairReadyEmailTransport.Result.ACCEPTED;
        });
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> worker(store(manager), transport).runNext());
            assertThat(entered.await(4, TimeUnit.SECONDS)).isTrue();
            try { assertThat(pool.submit(() -> worker(store(manager), transport).runNext()).get(4, TimeUnit.SECONDS)).isFalse(); }
            finally { release.countDown(); }
            assertThat(first.get(4, TimeUnit.SECONDS)).isTrue();
        }
        verify(transport, times(1)).send(any(), any());
        assertThat(state()).isEqualTo("ACEPTADO");
        assertThat(attempts()).isEqualTo(1);
    }

    @Test void lockedFirstCandidateDoesNotStarveNextEligibleEvent() throws Exception {
        Fixture other = fixture();
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var transport = mock(RepairReadyEmailTransport.class);
        when(transport.send(any(), any())).thenReturn(RepairReadyEmailTransport.Result.ACCEPTED);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var holder = pool.submit(() -> new TransactionTemplate(manager).executeWithoutResult(tx -> {
                jdbc.queryForList("SELECT id FROM reparacion_email_eventos WHERE id=? FOR UPDATE", fixture.event());
                locked.countDown();
                await(release);
            }));
            assertThat(locked.await(4, TimeUnit.SECONDS)).isTrue();
            try { assertThat(pool.submit(() -> worker(store(manager), transport).runNext()).get(4, TimeUnit.SECONDS)).isTrue(); }
            finally { release.countDown(); }
            holder.get(4, TimeUnit.SECONDS);
        }
        assertThat(state()).isEqualTo("PENDIENTE");
        assertThat(jdbc.queryForObject("SELECT estado FROM reparacion_email_eventos WHERE id=?", String.class, other.event())).isEqualTo("ACEPTADO");
        verify(transport, times(1)).send(any(), any());
    }

    @Test void claimScanStopsAtTwentyLockedCandidates() throws Exception {
        for (int i = 0; i < 20; i++) fixture();
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var transport = mock(RepairReadyEmailTransport.class);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var holder = pool.submit(() -> new TransactionTemplate(manager).executeWithoutResult(tx -> {
                assertThat(jdbc.queryForList("SELECT id FROM reparacion_email_eventos ORDER BY available_at,created_at,id LIMIT 20 FOR UPDATE", UUID.class)).hasSize(20);
                locked.countDown();
                await(release);
            }));
            assertThat(locked.await(4, TimeUnit.SECONDS)).isTrue();
            try { assertThat(pool.submit(() -> worker(store(manager), transport).runNext()).get(4, TimeUnit.SECONDS)).isFalse(); }
            finally { release.countDown(); }
            holder.get(4, TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForObject("SELECT sum(attempt_count) FROM reparacion_email_eventos", Long.class)).isZero();
        verifyNoInteractions(transport);
    }

    @Test void ackLockWaitPastLeaseExpiryCannotAccept() throws Exception {
        var entered = new CountDownLatch(1);
        var finishTransport = new CountDownLatch(1);
        var rowLocked = new CountDownLatch(1);
        var expireAndCommit = new CountDownLatch(1);
        var transport = mock(RepairReadyEmailTransport.class);
        when(transport.send(any(), any())).thenAnswer(call -> {
            entered.countDown();
            await(finishTransport);
            return RepairReadyEmailTransport.Result.ACCEPTED;
        });
        try (var pool = Executors.newFixedThreadPool(2)) {
            var running = pool.submit(() -> worker(store(manager), transport).runNext());
            assertThat(entered.await(4, TimeUnit.SECONDS)).isTrue();
            var holder = pool.submit(() -> new TransactionTemplate(manager).executeWithoutResult(tx -> {
                jdbc.queryForList("SELECT id FROM reparacion_email_eventos WHERE id=? FOR UPDATE", fixture.event());
                rowLocked.countDown();
                await(expireAndCommit);
                expire(fixture.event());
            }));
            assertThat(rowLocked.await(4, TimeUnit.SECONDS)).isTrue();
            try {
                finishTransport.countDown();
                awaitAckLock();
            } finally { expireAndCommit.countDown(); finishTransport.countDown(); }
            holder.get(4, TimeUnit.SECONDS);
            assertThat(running.get(4, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(state()).isEqualTo("EN_CURSO");
        assertThat(worker(store(manager), transport).runNext()).isFalse();
        assertThat(state()).isEqualTo("INCIERTO");
        verify(transport, times(1)).send(any(), any());
    }

    @Test void replacedTokenCannotBeOverwrittenByAnOldWorker() {
        UUID replacement = UUID.randomUUID();
        var transport = mock(RepairReadyEmailTransport.class);
        when(transport.send(any(), any())).thenAnswer(call -> {
            jdbc.update("UPDATE reparacion_email_eventos SET lease_token=? WHERE id=?", replacement, fixture.event());
            return RepairReadyEmailTransport.Result.ACCEPTED;
        });
        assertThat(worker(store(manager), transport).runNext()).isTrue();
        assertThat(state()).isEqualTo("EN_CURSO");
        assertThat(jdbc.queryForObject("SELECT lease_token FROM reparacion_email_eventos WHERE id=?", UUID.class, fixture.event())).isEqualTo(replacement);
        assertThat(worker(store(manager), transport).runNext()).isFalse();
        verify(transport, times(1)).send(any(), any());
    }

    @ParameterizedTest @ValueSource(strings = {"PRE_SEND_FAILURE", "DISABLED", "UNCERTAIN", "null", "throw"})
    void certaintyControlsBackoffAndNeverImmediateRetry(String result) {
        var transport = mock(RepairReadyEmailTransport.class);
        if (result.equals("throw")) when(transport.send(any(), any())).thenThrow(new IllegalStateException("Synthetic transport ambiguity"));
        else when(transport.send(any(), any())).thenReturn(result.equals("null") ? null : RepairReadyEmailTransport.Result.valueOf(result));
        assertThat(worker(store(manager), transport).runNext()).isTrue();
        boolean known = result.equals("PRE_SEND_FAILURE") || result.equals("DISABLED");
        assertThat(state()).isEqualTo(known ? "FALLO_PREVIO" : "INCIERTO");
        if (known) assertThat(jdbc.queryForObject("SELECT EXTRACT(EPOCH FROM available_at-updated_at) FROM reparacion_email_eventos WHERE id=?", Long.class, fixture.event())).isEqualTo(30);
        assertThat(worker(store(manager), transport).runNext()).isFalse();
        verify(transport, times(1)).send(any(), any());
        assertThat(attempts()).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(ints = {1, 2, 8, 9})
    void retryUsesSameEventAndBoundedExponentialBackoff(int previousAttempts) {
        jdbc.update("UPDATE reparacion_email_eventos SET estado='FALLO_PREVIO',attempt_count=? WHERE id=?", previousAttempts, fixture.event());
        var transport = mock(RepairReadyEmailTransport.class);
        when(transport.send(any(), any())).thenReturn(RepairReadyEmailTransport.Result.PRE_SEND_FAILURE);
        assertThat(worker(store(manager), transport).runNext()).isTrue();
        assertThat(attempts()).isEqualTo(previousAttempts + 1);
        assertThat(jdbc.queryForObject("SELECT EXTRACT(EPOCH FROM available_at-updated_at) FROM reparacion_email_eventos WHERE id=?", Long.class, fixture.event()))
                .isEqualTo(Math.min(3600, 30L << Math.min(previousAttempts, 7)));
        assertThat(worker(store(manager), transport).runNext()).isFalse();
        verify(transport, times(1)).send(any(), any());
    }

    @ParameterizedTest @ValueSource(strings = {"cap", "future", "missing", "invalid", "state", "closed", "inactive", "foreign-equipment", "foreign-customer"})
    void ineligibleOrInvalidCurrentTargetsNeverSend(String reason) {
        switch (reason) {
            case "cap" -> jdbc.update("UPDATE reparacion_email_eventos SET estado='FALLO_PREVIO',attempt_count=10 WHERE id=?", fixture.event());
            case "future" -> jdbc.update("UPDATE reparacion_email_eventos SET available_at=clock_timestamp()+INTERVAL '1 hour' WHERE id=?", fixture.event());
            case "missing" -> jdbc.update("UPDATE clientes SET email=NULL WHERE id=?", fixture.customer());
            case "invalid" -> jdbc.update("UPDATE clientes SET email='not an address' WHERE id=?", fixture.customer());
            case "state" -> jdbc.update("UPDATE reparaciones SET estado='EN_PROCESO' WHERE id=?", fixture.repair());
            case "closed" -> closeWorkshop();
            case "inactive" -> jdbc.update("UPDATE talleres SET activo=false WHERE id=?", fixture.workshop());
            default -> {
                Fixture foreign = fixture();
                jdbc.update("DELETE FROM reparacion_email_eventos WHERE id=?", foreign.event());
                if (reason.equals("foreign-equipment")) jdbc.update("UPDATE reparaciones SET equipo_id=? WHERE id=?", foreign.equipment(), fixture.repair());
                else jdbc.update("UPDATE equipos SET cliente_id=? WHERE id=?", foreign.customer(), fixture.equipment());
            }
        }
        ResendEmailClient client = mock(ResendEmailClient.class);
        boolean claimed = worker(store(manager), https(clientProvider(client))).runNext();
        if (reason.equals("missing")) {
            assertThat(claimed).isTrue();
            assertThat(state()).isEqualTo("SIN_EMAIL");
            jdbc.update("UPDATE clientes SET email=? WHERE id=?", UUID.randomUUID()+"@corrected.synthetic.invalid", fixture.customer());
            assertThat(worker(store(manager), https(clientProvider(client))).runNext()).isFalse();
            assertThat(state()).isEqualTo("SIN_EMAIL");
        }
        else if (reason.equals("invalid")) { assertThat(claimed).isTrue(); assertThat(state()).isEqualTo("FALLO_PREVIO"); }
        else { assertThat(claimed).isFalse(); assertThat(attempts()).isEqualTo(reason.equals("cap") ? 10 : 0); }
        verifyNoInteractions(client);
    }

    @Test void exclusiveWorkshopAdmissionStopsClaimBeforeEventLock() throws Exception {
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var transport = mock(RepairReadyEmailTransport.class);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var holder = pool.submit(() -> new TransactionTemplate(manager).executeWithoutResult(tx -> {
                new WorkshopClosureGate(jdbc).lockExclusive(fixture.workshop());
                locked.countDown();
                await(release);
            }));
            assertThat(locked.await(4, TimeUnit.SECONDS)).isTrue();
            try { assertThat(pool.submit(() -> worker(store(manager), transport).runNext()).get(4, TimeUnit.SECONDS)).isFalse(); }
            finally { release.countDown(); }
            holder.get(4, TimeUnit.SECONDS);
        }
        assertThat(state()).isEqualTo("PENDIENTE");
        verifyNoInteractions(transport);
    }

    @Test void expiryRecoveryIsBoundedAndNeverResurrectsAnyAttempt() {
        for (int i = 0; i < 20; i++) fixture();
        jdbc.update("UPDATE reparacion_email_eventos SET estado='EN_CURSO',attempt_count=1,lease_token=?,lease_until=clock_timestamp()-INTERVAL '1 second',updated_at=clock_timestamp()-INTERVAL '2 seconds'", UUID.randomUUID());
        var transport = mock(RepairReadyEmailTransport.class);
        assertThat(worker(store(manager), transport).runNext()).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reparacion_email_eventos WHERE estado='INCIERTO'", Long.class)).isEqualTo(20);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reparacion_email_eventos WHERE estado='EN_CURSO'", Long.class)).isEqualTo(1);
        assertThat(worker(store(manager), transport).runNext()).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reparacion_email_eventos WHERE estado='INCIERTO'", Long.class)).isEqualTo(21);
        verifyNoInteractions(transport);
    }

    @Test void metadataAndRepresentationsNeverContainRecipientOrBearerCode() {
        var durable = store(manager);
        var claim = durable.claimNext();
        var target = durable.target(claim);
        assertThat(claim.toString()).doesNotContain(fixture.tracking(), target.recipient(), claim.token().toString());
        assertThat(target.toString()).doesNotContain(target.recipient(), target.trackingCode());
        assertThat(jdbc.queryForList("SELECT * FROM reparacion_email_eventos WHERE id=?", fixture.event()).toString()).doesNotContain(target.recipient(), target.trackingCode());
        durable.acknowledge(claim, RepairReadyEmailStore.Outcome.UNCERTAIN);
    }

    /** The existing closure proof and deferred guards remain active; no direct state bypass. */
    private void closeWorkshop() {
        long owner = jdbc.queryForObject("INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version) VALUES(?,?,?,'ADMIN',?,true,true,0) RETURNING id",
                Long.class, UUID.randomUUID().toString(), UUID.randomUUID()+"@owner.synthetic.invalid", "Synthetic-not-a-login-secret", fixture.workshop());
        UUID closure = UUID.randomUUID();
        new TransactionTemplate(manager).executeWithoutResult(tx -> {
            new WorkshopClosureGate(jdbc).lockExclusive(fixture.workshop());
            var now = jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant();
            String hash = hex();
            jdbc.update("""
                    INSERT INTO cuenta_cierre_confirmaciones(token_hash,user_id,taller_id,token_version,session_hash,proposito,
                        operacion_id,cierre_referencia,cierre_version,creada_en,expira_en)
                    VALUES(?,?,?,0,?,'CERRAR',?,?,0,?,?)
                    """, hash, owner, fixture.workshop(), hex(), closure, closure, Timestamp.from(now), Timestamp.from(now.plusSeconds(120)));
            jdbc.update("UPDATE cuenta_cierre_confirmaciones SET usada_en=? WHERE token_hash=?", Timestamp.from(now), hash);
            var receipt = new WorkshopClosureStore(jdbc, Clock.fixed(now, ZoneOffset.UTC)).restrict(fixture.workshop(), owner, closure);
            jdbc.update("""
                    INSERT INTO cuenta_cierre_operaciones(operacion_id,taller_id,user_id,proposito,cierre_referencia,cierre_version,
                        request_digest,proof_hash,estado_resultante,politica,confirmado_en,reversible_hasta,eliminacion_prevista_en,registrada_en)
                    VALUES(?,?,?,'CERRAR',?,1,?,?,'RESTRINGIDO','ordenfix-cierre/1',?,?,?,?)
                    """, closure, fixture.workshop(), owner, closure, hex(), hash, Timestamp.from(receipt.confirmedAt()),
                    Timestamp.from(receipt.reversibleUntil()), Timestamp.from(receipt.deletionExpectedBy()), Timestamp.from(now));
        });
    }
    private static String hex() { return (UUID.randomUUID().toString()+UUID.randomUUID()).replace("-", ""); }

    private void expire(UUID event) {
        jdbc.update("UPDATE reparacion_email_eventos SET lease_until=clock_timestamp()-INTERVAL '1 second',updated_at=clock_timestamp()-INTERVAL '2 seconds' WHERE id=? AND estado='EN_CURSO'", event);
    }
    private int attempts() { return jdbc.queryForObject("SELECT attempt_count FROM reparacion_email_eventos WHERE id=?", Integer.class, fixture.event()); }
    private static void await(CountDownLatch latch) {
        try { assertThat(latch.await(4, TimeUnit.SECONDS)).isTrue(); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new AssertionError(interrupted); }
    }
    private void awaitAckLock() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        boolean waiting = false;
        while (System.nanoTime() < deadline) {
            waiting = Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM pg_stat_activity WHERE datname=current_database() AND wait_event_type='Lock' AND query LIKE '%FROM public.reparacion_email_eventos%FOR UPDATE%')", Boolean.class));
            if (waiting) break;
            Thread.sleep(10);
        }
        assertThat(waiting).as("ACK actually waited on the held PostgreSQL row lock").isTrue();
    }
    @SuppressWarnings("unchecked") private ObjectProvider<ResendEmailClient> clientProvider(ResendEmailClient client) {
        ObjectProvider<ResendEmailClient> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(client);
        return provider;
    }
    private ResendRepairReadyEmailTransport https(ObjectProvider<ResendEmailClient> provider) {
        return new ResendRepairReadyEmailTransport(provider, "Sender <no-reply@synthetic.invalid>", "https://repair.synthetic.invalid", true, true, true, "false", admitting());
    }

    /** Delegates the physical PostgreSQL commit, then reports connection uncertainty once. */
    private static final class CommitThenThrow extends AbstractDataSource {
        final UUID event;
        final String committedState;
        final AtomicBoolean armed = new AtomicBoolean();
        final AtomicInteger failures = new AtomicInteger();
        CommitThenThrow(UUID event, String committedState) { this.event = event; this.committedState = committedState; }
        @Override public Connection getConnection() throws SQLException { return wrap(source.getConnection()); }
        @Override public Connection getConnection(String user, String password) throws SQLException { return wrap(source.getConnection(user, password)); }
        private Connection wrap(Connection physical) {
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (proxy, method, args) -> {
                Object result;
                try { result = method.invoke(physical, args); }
                catch (InvocationTargetException failure) { throw failure.getCause(); }
                if (method.getName().equals("commit") && armed.get()) {
                    try (var check = physical.prepareStatement("SELECT estado FROM reparacion_email_eventos WHERE id=?")) {
                        check.setObject(1, event);
                        try (var rows = check.executeQuery()) {
                            if (rows.next() && committedState.equals(rows.getString(1)) && armed.compareAndSet(true, false)) {
                                failures.incrementAndGet();
                                throw new SQLException("Synthetic uncertainty after physical PostgreSQL commit", "08006");
                            }
                        }
                    }
                }
                return result;
            });
        }
    }

    private Fixture fixture() {
        String identity = UUID.randomUUID().toString();
        long workshop = jdbc.queryForObject("INSERT INTO talleres(nombre) VALUES('Synthetic email worker') RETURNING id", Long.class);
        long customer = jdbc.queryForObject("INSERT INTO clientes(nombre,apellido,telefono,email,taller_id) VALUES('Synthetic','Customer',?,?,?) RETURNING id", Long.class,
                identity.substring(0, 18), identity + "@customer.synthetic.invalid", workshop);
        long equipment = jdbc.queryForObject("INSERT INTO equipos(marca,modelo,cliente_id,taller_id) VALUES('Synthetic','Fixture',?,?) RETURNING id", Long.class, customer, workshop);
        String tracking = identity.replace("-", "").substring(0, 20);
        long repair = jdbc.queryForObject("INSERT INTO reparaciones(descripcion_problema,estado,equipo_id,taller_id,codigo_seguimiento) VALUES('Synthetic issue','COMPLETADO',?,?,?) RETURNING id", Long.class, equipment, workshop, tracking);
        UUID event = UUID.randomUUID();
        jdbc.update("INSERT INTO reparacion_email_eventos(id,taller_id,reparacion_id,evento,estado,created_at) VALUES(?,?,?,'COMPLETADO','PENDIENTE',clock_timestamp())", event, workshop, repair);
        return new Fixture(event, workshop, repair, equipment, customer, tracking);
    }

    private RepairReadyEmailStore store(org.springframework.transaction.PlatformTransactionManager transactions) {
        var transactionalJdbc = new JdbcTemplate(((DataSourceTransactionManager) transactions).getDataSource());
        return new RepairReadyEmailStore(transactionalJdbc, transactions, new WorkshopClosureGate(transactionalJdbc));
    }
    @SuppressWarnings("unchecked")
    private RepairReadyEmailWorker worker(RepairReadyEmailStore store, RepairReadyEmailTransport transport) {
        ObjectProvider<RepairReadyEmailTransport> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(transport);
        return new RepairReadyEmailWorker(store, provider, true, true, true, "false");
    }
    private String state() { return jdbc.queryForObject("SELECT estado FROM reparacion_email_eventos WHERE id=?", String.class, fixture.event()); }
    private record Fixture(UUID event, long workshop, long repair, long equipment, long customer, String tracking) {}
}
