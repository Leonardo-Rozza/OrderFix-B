package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureBusyException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.reparacion.RepairReadyEmailStatusDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.Arguments;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Pure metadata/transaction tests; ApiIT owns real HTTP, PostgreSQL locks and rollback proof. */
class RepairReadyEmailStatusServiceTest {
    private static final long REPAIR_ID = 33L;
    private static final long WORKSHOP_ID = 7L;
    private static final Instant NOW = Instant.parse("2026-10-04T20:00:00Z");
    private static final String[] STATES = {"PENDIENTE", "SIN_EMAIL", "EN_CURSO", "ACEPTADO", "FALLO_PREVIO", "INCIERTO"};

    @Test void getIsReadOnlyReadCommittedAndBeginsBeforeTenantAdmission() throws Exception {
        var f = new Fixture();
        assertThat(f.service.getStatus(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO("SIN_EMAIL", true));
        var order = inOrder(f.manager, f.tenant, f.jdbc);
        order.verify(f.manager).getTransaction(any());
        order.verify(f.tenant).currentTallerId();
        order.verify(f.jdbc).queryForList(anyString(), eq(Long.class), eq(REPAIR_ID), eq(WORKSHOP_ID));
        order.verify(f.jdbc).queryForObject("SELECT clock_timestamp()", Timestamp.class);
        order.verify(f.jdbc).query(anyString(), Fixture.mapper(), eq(REPAIR_ID), eq(WORKSHOP_ID));
        order.verify(f.manager).commit(f.status);
        assertDefinition(f, true);
        assertNoMutation(f);
        var sql = ArgumentCaptor.forClass(String.class);
        verify(f.jdbc).queryForList(sql.capture(), eq(Long.class), eq(REPAIR_ID), eq(WORKSHOP_ID));
        assertThat(sql.getValue()).doesNotContain("FOR UPDATE");
    }

    @Test void tenantAdmissionRunsInsideAnActualTransactionNotOnlyARequestedDefinition() throws Exception {
        var f = new Fixture();
        var pool = mock(DataSource.class);
        var connection = mock(Connection.class);
        when(pool.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        when(connection.getTransactionIsolation()).thenReturn(Connection.TRANSACTION_READ_COMMITTED);
        when(f.tenant.currentTallerId()).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
            return WORKSHOP_ID;
        });
        var service = new RepairReadyEmailStatusService(f.jdbc, new DataSourceTransactionManager(pool),
                f.tenant, true, true, true, "false");
        assertThat(service.getStatus(REPAIR_ID).estado()).isEqualTo("SIN_EMAIL");
        verify(connection).commit();
        verify(connection, never()).rollback();
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
        assertThat(TransactionSynchronizationManager.getResourceMap()).isEmpty();
    }

    @ParameterizedTest @MethodSource("disabledStates")
    void everyDisabledBarrierPreservesEveryPersistedState(String state, int barrier) throws Exception {
        var f = new Fixture();
        f.state = state;
        f.service = f.service(barrier != 0, barrier != 1, barrier != 2, barrier == 3 ? "true" : "false");
        assertThat(f.service.getStatus(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO(state, false));
        assertThat(f.service.retry(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO(state, false));
        assertNoMutation(f);
    }

    static Stream<Arguments> disabledStates() {
        return Stream.of(STATES).flatMap(state -> IntStream.range(0, 4).mapToObj(barrier -> Arguments.of(state, barrier)));
    }

    @ParameterizedTest @NullAndEmptySource @ValueSource(strings = {"true", "unknown", "FALSE", " false", "false "})
    void quarantineMustBeLiteralFalse(String quarantine) throws Exception {
        var f = new Fixture();
        f.service = f.service(true, true, true, quarantine);
        assertThat(f.service.retry(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO("SIN_EMAIL", false));
        assertNoMutation(f);
    }

    @Test void onlyAbsentEventsDeriveDisabledOrNoEvent() throws Exception {
        var f = new Fixture();
        f.eventId = null;
        f.state = null;
        assertThat(f.service.getStatus(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO("NO_EVENTO", false));
        assertThat(f.service.retry(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO("NO_EVENTO", false));
        f.service = f.service(false, true, true, "false");
        assertThat(f.service.getStatus(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO("DESHABILITADO", false));
        assertThat(f.service.retry(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO("DESHABILITADO", false));
        assertNoMutation(f);
    }

    @ParameterizedTest @MethodSource("incoherentStates")
    void changedRepairRelationsDoNotEraseEventTruth(String state, String drift) throws Exception {
        var f = new Fixture();
        f.state = state;
        switch (drift) {
            case "delivered" -> f.repairState = "ENTREGADO";
            case "equipment" -> f.equipmentId = null;
            case "customer" -> f.customerId = null;
            case "inactive" -> f.active = false;
            case "closed" -> f.closure = "RESTRINGIDO";
            default -> throw new AssertionError(drift);
        }
        assertThat(f.service.getStatus(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO(state, false));
        assertThat(f.service.retry(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO(state, false));
        assertNoMutation(f);
    }

    static Stream<Arguments> incoherentStates() {
        return Stream.of("SIN_EMAIL", "FALLO_PREVIO").flatMap(state ->
                Stream.of("delivered", "equipment", "customer", "inactive", "closed").map(drift -> Arguments.of(state, drift)));
    }

    @ParameterizedTest @ValueSource(strings = {"PENDIENTE", "EN_CURSO", "ACEPTADO", "INCIERTO"})
    void pendingInFlightAcceptedAndUncertainEventsAreNeverRequeued(String state) throws Exception {
        var f = new Fixture();
        f.state = state;
        assertThat(f.service.getStatus(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO(state, false));
        assertThat(f.service.retry(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO(state, false));
        assertNoMutation(f);
    }

    @ParameterizedTest @NullAndEmptySource
    @ValueSource(strings = {" ", " recipient@synthetic.invalid", "recipient@synthetic.invalid ",
            "Name <recipient@synthetic.invalid>", "group:recipient@synthetic.invalid;",
            "first@synthetic.invalid,second@synthetic.invalid", "recipient\n@synthetic.invalid",
            "recipient\t@synthetic.invalid", "not-an-address", "bad@@synthetic.invalid"})
    void invalidEmailNeverQualifiesOrRequeues(String email) throws Exception {
        var f = new Fixture();
        f.email = email;
        assertThat(f.service.getStatus(REPAIR_ID).reintentable()).isFalse();
        assertThat(f.service.retry(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO("SIN_EMAIL", false));
        assertNoMutation(f);
    }

    @ParameterizedTest @ValueSource(strings = {"recipient@synthetic.invalid", "first+tag@example.org"})
    void correctedEmailRequeuesWithoutResettingAttemptsOrFutureAvailability(String email) throws Exception {
        var f = new Fixture();
        f.email = email;
        f.attempts = 9;
        f.available = NOW.plusSeconds(3600);
        assertThat(f.service.retry(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO("PENDIENTE", false));
        assertMinimalUpdate(f);
        assertThat(f.attempts).isEqualTo(9);
        assertThat(f.available).isEqualTo(NOW.plusSeconds(3600));
    }

    @Test void retryLocksRepairThenEventBeforeClockAndReread() throws Exception {
        var f = new Fixture();
        assertThat(f.service.retry(REPAIR_ID).estado()).isEqualTo("PENDIENTE");
        var order = inOrder(f.manager, f.tenant, f.jdbc);
        order.verify(f.manager).getTransaction(any());
        order.verify(f.tenant).currentTallerId();
        order.verify(f.jdbc).queryForList(contains("public.reparaciones"), eq(Long.class), eq(REPAIR_ID), eq(WORKSHOP_ID));
        order.verify(f.jdbc).queryForList(contains("public.reparacion_email_eventos"), eq(UUID.class), eq(WORKSHOP_ID), eq(REPAIR_ID));
        order.verify(f.jdbc).queryForObject("SELECT clock_timestamp()", Timestamp.class);
        order.verify(f.jdbc).query(anyString(), Fixture.mapper(), eq(REPAIR_ID), eq(WORKSHOP_ID));
        order.verify(f.jdbc).update(anyString(), any(Object[].class));
        order.verify(f.manager).commit(f.status);
        assertDefinition(f, false);
        var sql = ArgumentCaptor.forClass(String.class);
        verify(f.jdbc).queryForList(sql.capture(), eq(Long.class), eq(REPAIR_ID), eq(WORKSHOP_ID));
        assertThat(sql.getValue()).endsWith("FOR UPDATE");
        verify(f.jdbc).queryForList(sql.capture(), eq(UUID.class), eq(WORKSHOP_ID), eq(REPAIR_ID));
        assertThat(sql.getValue()).contains("evento='COMPLETADO'").contains("FOR UPDATE");
    }

    @Test void dueBoundaryUsesPostLockDatabaseClockAndPreservesBackoff() throws Exception {
        var f = new Fixture();
        f.state = "FALLO_PREVIO";
        f.attempts = 9;
        f.available = NOW.plusSeconds(30);
        assertThat(f.service.getStatus(REPAIR_ID).reintentable()).isFalse();
        when(f.jdbc.queryForList(contains("public.reparacion_email_eventos"), eq(UUID.class), any(Object[].class)))
                .thenAnswer(call -> { f.databaseNow = f.available; return List.of(f.eventId); });
        assertThat(f.service.retry(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO("PENDIENTE", false));
        assertMinimalUpdate(f);
        assertThat(f.available).isEqualTo(NOW.plusSeconds(30));
        assertThat(f.attempts).isEqualTo(9);
    }

    @Test void futureFailureAndAttemptCapNeverRequeue() throws Exception {
        var f = new Fixture();
        f.state = "FALLO_PREVIO";
        f.available = NOW.plusNanos(1);
        assertThat(f.service.retry(REPAIR_ID).reintentable()).isFalse();
        f.available = NOW;
        f.attempts = 10;
        assertThat(f.service.retry(REPAIR_ID).estado()).isEqualTo("FALLO_PREVIO");
        f.state = "SIN_EMAIL";
        assertThat(f.service.retry(REPAIR_ID).estado()).isEqualTo("SIN_EMAIL");
        assertNoMutation(f);
    }

    @Test void repeatedRetryChangesMetadataOnlyOnce() throws Exception {
        var f = new Fixture();
        assertThat(f.service.retry(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO("PENDIENTE", false));
        assertThat(f.service.retry(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO("PENDIENTE", false));
        verify(f.jdbc, times(1)).update(anyString(), any(Object[].class));
    }

    @Test void unsuccessfulConditionalUpdateReturnsRereadTruth() throws Exception {
        var f = new Fixture();
        when(f.jdbc.update(anyString(), any(Object[].class))).thenAnswer(call -> { f.state = "EN_CURSO"; return 0; });
        assertThat(f.service.retry(REPAIR_ID)).isEqualTo(new RepairReadyEmailStatusDTO("EN_CURSO", false));
        verify(f.jdbc, times(2)).query(anyString(), Fixture.mapper(), any(Object[].class));
    }

    @Test void missingOrForeignRepairUsesSameNotFoundAndNeverReadsEvent() throws Exception {
        var f = new Fixture();
        f.repairExists = false;
        assertThatThrownBy(() -> f.service.getStatus(REPAIR_ID)).isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Reparación no encontrada.");
        assertThatThrownBy(() -> f.service.retry(REPAIR_ID)).isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Reparación no encontrada.");
        verify(f.jdbc, never()).queryForList(anyString(), eq(UUID.class), any(Object[].class));
        verify(f.jdbc, never()).query(anyString(), Fixture.mapper(), any(Object[].class));
        verify(f.manager, times(2)).rollback(f.status);
        assertNoMutation(f);
    }

    @Test void closureAdmissionFailureRollsBackBeforeAnyRepairOrEventRead() throws Exception {
        var f = new Fixture();
        var failure = new WorkshopClosureBusyException();
        when(f.tenant.currentTallerId()).thenThrow(failure);
        assertThatThrownBy(() -> f.service.retry(REPAIR_ID)).isSameAs(failure);
        verifyNoInteractions(f.jdbc);
        verify(f.manager).rollback(f.status);
        verify(f.manager, never()).commit(any());
    }

    @Test void sqlFailureRollsBackAndIsNotConvertedToARequeueOrSuccess() throws Exception {
        var f = new Fixture();
        var failure = new IllegalStateException("Synthetic write failure");
        when(f.jdbc.update(anyString(), any(Object[].class))).thenThrow(failure);
        assertThatThrownBy(() -> f.service.retry(REPAIR_ID)).isSameAs(failure);
        verify(f.manager).rollback(f.status);
        verify(f.manager, never()).commit(any());
        assertThat(f.state).isEqualTo("SIN_EMAIL");
    }

    @Test void unknownCommitDoesNotReturnSuccessOrCompensate() throws Exception {
        var f = new Fixture();
        var failure = new TransactionSystemException("Synthetic unknown commit");
        doThrow(failure).when(f.manager).commit(f.status);
        assertThatThrownBy(() -> f.service.retry(REPAIR_ID)).isSameAs(failure);
        verify(f.manager, never()).rollback(any());
        verify(f.jdbc, times(1)).update(anyString(), any(Object[].class));
    }

    private static void assertDefinition(Fixture f, boolean readOnly) {
        var definition = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(f.manager).getTransaction(definition.capture());
        assertThat(definition.getValue().getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRED);
        assertThat(definition.getValue().getIsolationLevel()).isEqualTo(TransactionDefinition.ISOLATION_READ_COMMITTED);
        assertThat(definition.getValue().getTimeout()).isEqualTo(5);
        assertThat(definition.getValue().isReadOnly()).isEqualTo(readOnly);
    }

    private static void assertNoMutation(Fixture f) {
        verify(f.jdbc, never()).update(anyString(), any(Object[].class));
    }

    private static void assertMinimalUpdate(Fixture f) {
        var sql = ArgumentCaptor.forClass(String.class);
        var args = ArgumentCaptor.forClass(Object[].class);
        verify(f.jdbc).update(sql.capture(), args.capture());
        assertThat(sql.getValue()).contains("SET estado='PENDIENTE',updated_at=?")
                .doesNotContain("available_at=", "attempt_count=", "lease_token=", "lease_until=", "accepted_at=");
        assertThat(args.getValue()).containsExactly(Timestamp.from(f.databaseNow), f.eventId, WORKSHOP_ID, REPAIR_ID);
    }

    private static final class Fixture {
        final JdbcTemplate jdbc = mock(JdbcTemplate.class);
        final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        final SimpleTransactionStatus status = new SimpleTransactionStatus();
        final TenantService tenant = mock(TenantService.class);
        final ResultSet row = mock(ResultSet.class);
        UUID eventId = UUID.fromString("00000000-0000-0000-0000-000000000033");
        String state = "SIN_EMAIL";
        String repairState = "COMPLETADO";
        Long equipmentId = 44L;
        Long customerId = 55L;
        String email = "recipient@synthetic.invalid";
        boolean active = true;
        String closure = "ABIERTO";
        int attempts = 0;
        Instant available = NOW;
        Instant databaseNow = NOW;
        boolean repairExists = true;
        RepairReadyEmailStatusService service;

        Fixture() throws Exception {
            when(manager.getTransaction(any())).thenReturn(status);
            when(tenant.currentTallerId()).thenReturn(WORKSHOP_ID);
            when(jdbc.queryForList(anyString(), eq(Long.class), any(Object[].class)))
                    .thenAnswer(call -> repairExists ? List.of(REPAIR_ID) : List.of());
            when(jdbc.queryForList(anyString(), eq(UUID.class), any(Object[].class)))
                    .thenAnswer(call -> eventId == null ? List.of() : List.of(eventId));
            when(jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class))
                    .thenAnswer(call -> Timestamp.from(databaseNow));
            when(row.getObject("event_id", UUID.class)).thenAnswer(call -> eventId);
            when(row.getString("event_state")).thenAnswer(call -> state);
            when(row.getString("repair_state")).thenAnswer(call -> repairState);
            when(row.getObject("equipment_id")).thenAnswer(call -> equipmentId);
            when(row.getObject("customer_id")).thenAnswer(call -> customerId);
            when(row.getString("email")).thenAnswer(call -> email);
            when(row.getBoolean("workshop_active")).thenAnswer(call -> active);
            when(row.getString("closure_state")).thenAnswer(call -> closure);
            when(row.getInt("attempt_count")).thenAnswer(call -> attempts);
            when(row.getTimestamp("available_at")).thenAnswer(call -> Timestamp.from(available));
            when(jdbc.query(anyString(), Fixture.mapper(), any(Object[].class))).thenAnswer(call -> {
                RowMapper<?> mapper = call.getArgument(1);
                return List.of(mapper.mapRow(row, 0));
            });
            when(jdbc.update(anyString(), any(Object[].class))).thenAnswer(call -> { state = "PENDIENTE"; return 1; });
            service = service(true, true, true, "false");
        }

        RepairReadyEmailStatusService service(boolean capture, boolean mail, boolean delivery, String quarantine) {
            return new RepairReadyEmailStatusService(jdbc, manager, tenant, capture, mail, delivery, quarantine);
        }

        static <T> RowMapper<T> mapper() { return any(); }
    }
}
