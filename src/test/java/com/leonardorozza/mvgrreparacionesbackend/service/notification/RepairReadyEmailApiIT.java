package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureGate;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureStore;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real JWT/security, HTTP and PostgreSQL/Flyway; the transport is mocked and scheduling is absent. */
@SpringBootTest(properties = {"spring.config.import=", "spring.config.additional-location=",
        "mail.enabled=true", "mail.from=OrdenFix <notificaciones@synthetic.invalid>",
        "ordenfix.reparaciones.email.enabled=true",
        "ordenfix.reparaciones.email.delivery-enabled=true", "ordenfix.recovery.quarantine=false",
        "mercadopago.enabled=false", "mercadopago.checkout-enabled=false", "photos.private.enabled=false",
        "exports.jobs.enabled=false", "ordenfix.cuenta.cierre.notifications-enabled=false"})
@Testcontainers
@Import(RepairReadyEmailApiIT.NoScheduling.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RepairReadyEmailApiIT {
    private static final String TABLE = "reparacion_email_eventos";
    private static final String PASSWORD = "api-synthetic-password";
    private static final ObjectMapper JSON = new ObjectMapper();
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("ready_email_api_synthetic").withUsername("fixture").withPassword("fixture")
            .withLabel("ordenfix.proof", "repair-ready-email-e2a");
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.PostgreSQLDialect");
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy security;
    @MockitoBean RepairReadyEmailTransport transport;
    @MockitoSpyBean TenantService tenant;
    @Autowired RepairReadyEmailStatusService statuses;
    @Autowired RepairReadyEmailStore store;
    @Autowired WorkshopClosureGate gate;
    @Autowired PlatformTransactionManager manager;
    private MockMvc mvc;
    private Fixture fixture;

    @BeforeEach
    void seed() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters((request, response, chain) -> {
            var http = (HttpServletRequest) request;
            if ("chunked".equals(http.getHeader("Transfer-Encoding"))) {
                chain.doFilter(new HttpServletRequestWrapper(http) {
                    @Override public int getContentLength() { return -1; }
                    @Override public long getContentLengthLong() { return -1; }
                }, response);
            } else chain.doFilter(request, response);
        }, security).build();
        jdbc.update("DELETE FROM " + TABLE);
        long workshop = jdbc.queryForObject("INSERT INTO talleres(nombre) VALUES('Email API fixture') RETURNING id", Long.class);
        jdbc.update("INSERT INTO suscripciones(taller_id,plan,estado,fecha_inicio) VALUES(?,'FREE','TRIAL',CURRENT_DATE)", workshop);
        String email = UUID.randomUUID() + "@owner.synthetic.invalid";
        long user = jdbc.queryForObject("""
                INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version)
                VALUES('API fixture',?,?,'ADMIN',?,true,true,0) RETURNING id
                """, Long.class, email, passwords.encode(PASSWORD), workshop);
        long customer = jdbc.queryForObject("""
                INSERT INTO clientes(nombre,apellido,telefono,email,taller_id)
                VALUES('Synthetic','Customer','00000000','customer@synthetic.invalid',?) RETURNING id
                """, Long.class, workshop);
        long equipment = jdbc.queryForObject("INSERT INTO equipos(marca,modelo,cliente_id,taller_id) VALUES('Synthetic','Equipment',?,?) RETURNING id",
                Long.class, customer, workshop);
        long repair = jdbc.queryForObject("""
                INSERT INTO reparaciones(descripcion_problema,estado,equipo_id,taller_id,codigo_seguimiento)
                VALUES('Synthetic issue','COMPLETADO',?,?,?) RETURNING id
                """, Long.class, equipment, workshop, UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        jdbc.update("INSERT INTO " + TABLE + "(id,taller_id,reparacion_id,evento,estado,created_at) VALUES(?,?,?,'COMPLETADO','PENDIENTE',clock_timestamp())",
                UUID.randomUUID(), workshop, repair);
        fixture = new Fixture(workshop, user, customer, equipment, repair, login(email));
    }

    @AfterEach
    void noDelivery() {
        TenantContext.clear();
        enabled(true);
        reset(tenant);
        verifyNoInteractions(transport);
    }

    @Test
    void authenticatedOwnerReadsOnlyPersistedStateAndRetryPermission() throws Exception {
        mvc.perform(get(route()).header("Authorization", bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.reintentable").value(false));
    }

    @Test
    void correctedMissingEmailCanBeRequeuedWithAnEmptyBody() throws Exception {
        jdbc.update("UPDATE " + TABLE + " SET estado='SIN_EMAIL' WHERE reparacion_id=?", fixture.repair());
        mvc.perform(post(route() + "/reintentos").header("Authorization", bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.reintentable").value(false));
        assertThat(jdbc.queryForObject("SELECT estado FROM " + TABLE + " WHERE reparacion_id=?", String.class, fixture.repair()))
                .isEqualTo("PENDIENTE");
    }

    @ParameterizedTest
    @CsvSource({"PENDIENTE,false", "SIN_EMAIL,true", "EN_CURSO,false", "ACEPTADO,false", "FALLO_PREVIO,true", "INCIERTO,false"})
    void persistedTruthSurvivesDisabledGatesWithoutWrites(String state, boolean retryable) throws Exception {
        state(state, state.equals("PENDIENTE") || state.equals("SIN_EMAIL") ? 0 : 1);
        var before = event();
        for (boolean on : new boolean[]{true, false}) {
            enabled(on);
            var response = mvc.perform(get(route()).header("Authorization", bearer()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value(state))
                    .andExpect(jsonPath("$.reintentable").value(on && retryable))
                    .andExpect(header().string("Cache-Control", "no-store, private"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(JSON.readTree(response).size()).isEqualTo(2);
            assertThat(response).doesNotContain("customer@synthetic.invalid", "tracking", "recipient", "lease", "error");
            assertThat(event()).isEqualTo(before);
        }
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void missingEventIsDerivedWithoutHistoricalEnqueue(boolean on) throws Exception {
        jdbc.update("DELETE FROM " + TABLE + " WHERE reparacion_id=?", fixture.repair());
        enabled(on);
        for (var request : java.util.List.of(get(route()), post(route() + "/reintentos"))) {
            mvc.perform(request.header("Authorization", bearer())).andExpect(status().isOk())
                    .andExpect(jsonPath("$.estado").value(on ? "NO_EVENTO" : "DESHABILITADO"))
                    .andExpect(jsonPath("$.reintentable").value(false));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM " + TABLE, Long.class)).isZero();
    }

    @Test
    void realEmployeeRoleCanReadAndRetryInItsWorkshop() throws Exception {
        String email = UUID.randomUUID() + "@employee.synthetic.invalid";
        user(fixture.workshop(), "USER", email);
        String token = login(email);
        state("SIN_EMAIL", 0);
        mvc.perform(get(route()).header("Authorization", "Bearer " + token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.reintentable").value(true));
        mvc.perform(post(route() + "/reintentos").header("Authorization", "Bearer " + token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("PENDIENTE"));
    }

    @Test
    void foreignAndMissingRepairAreIndistinguishable() throws Exception {
        long foreign = jdbc.queryForObject("INSERT INTO talleres(nombre) VALUES('Foreign API fixture') RETURNING id", Long.class);
        String email = UUID.randomUUID() + "@foreign.synthetic.invalid";
        user(foreign, "ADMIN", email);
        String token = login(email);
        for (String suffix : java.util.List.of("", "/reintentos")) {
            var foreignResponse = mvc.perform((suffix.isEmpty() ? get(route()) : post(route() + suffix))
                            .header("Authorization", "Bearer " + token)).andExpect(status().isNotFound()).andReturn().getResponse();
            String missing = "/api/reparaciones/9223372036854775807/notificacion-email" + suffix;
            var missingResponse = mvc.perform((suffix.isEmpty() ? get(missing) : post(missing))
                            .header("Authorization", bearer())).andExpect(status().isNotFound()).andReturn().getResponse();
            assertThat(JSON.readTree(foreignResponse.getContentAsString()).path("message"))
                    .isEqualTo(JSON.readTree(missingResponse.getContentAsString()).path("message"));
        }
    }

    @ParameterizedTest @ValueSource(strings = {"inactive", "unverified", "epoch", "workshop"})
    void currentAccountAndWorkshopBarriersCannotBeBypassed(String barrier) throws Exception {
        if (barrier.equals("inactive")) jdbc.update("UPDATE users SET active=false WHERE id=?", fixture.user());
        if (barrier.equals("unverified")) jdbc.update("UPDATE users SET email_verificado=false WHERE id=?", fixture.user());
        if (barrier.equals("epoch")) jdbc.update("UPDATE users SET token_version=token_version+1 WHERE id=?", fixture.user());
        if (barrier.equals("workshop")) jdbc.update("UPDATE talleres SET activo=false WHERE id=?", fixture.workshop());
        var before = event();
        for (var request : java.util.List.of(get(route()), post(route() + "/reintentos"))) {
            mvc.perform(request.header("Authorization", bearer())).andExpect(status().isForbidden());
        }
        assertThat(event()).isEqualTo(before);
    }

    @Test
    void unauthenticatedAndMalformedJwtAreRejected() throws Exception {
        mvc.perform(get(route())).andExpect(status().isForbidden());
        mvc.perform(post(route() + "/reintentos").header("Authorization", "Bearer invalid.synthetic.jwt"))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest @ValueSource(strings = {" ", "{}", "null", "\n", "recipient@synthetic.invalid"})
    void anyActualBodyByteIsRejectedIncludingUnknownLengthInput(String body) throws Exception {
        state("SIN_EMAIL", 0);
        var before = event();
        for (boolean chunked : new boolean[]{false, true}) {
            var request = post(route() + "/reintentos").header("Authorization", bearer()).contentType(APPLICATION_JSON).content(body);
            if (chunked) request.header("Transfer-Encoding", "chunked");
            mvc.perform(request).andExpect(status().isBadRequest());
        }
        assertThat(event()).isEqualTo(before);
    }

    @Test
    void zeroByteUnknownLengthBodyIsAcceptedButRecipientQueryIsRejected() throws Exception {
        state("SIN_EMAIL", 0);
        var before = event();
        var rejected = mvc.perform(post(route() + "/reintentos?recipient=private%40synthetic.invalid")
                        .header("Authorization", bearer())).andExpect(status().isBadRequest()).andReturn().getResponse();
        assertThat(rejected.getContentAsString()).doesNotContain("private@synthetic.invalid", "private%40synthetic.invalid");
        assertThat(event()).isEqualTo(before);
        mvc.perform(post(route() + "/reintentos").header("Authorization", bearer()).header("Transfer-Encoding", "chunked"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("PENDIENTE"));
    }

    @ParameterizedTest @ValueSource(strings = {"", "bad", "Name <customer@synthetic.invalid>", "a@synthetic.invalid,b@synthetic.invalid", " customer@synthetic.invalid", "group:a@synthetic.invalid;"})
    void absentOrInvalidCurrentEmailDoesNotRequeue(String email) throws Exception {
        state("SIN_EMAIL", 0);
        jdbc.update("UPDATE clientes SET email=? WHERE id=?", email, fixture.customer());
        var before = event();
        mvc.perform(post(route() + "/reintentos").header("Authorization", bearer())).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("SIN_EMAIL")).andExpect(jsonPath("$.reintentable").value(false));
        assertThat(event()).isEqualTo(before);
    }

    @ParameterizedTest @ValueSource(strings = {"ENTREGADO", "foreign-equipment", "foreign-customer"})
    void dispatchIneligibilityNeverHidesPersistedState(String change) throws Exception {
        state("FALLO_PREVIO", 2);
        if (change.equals("ENTREGADO")) jdbc.update("UPDATE reparaciones SET estado='ENTREGADO' WHERE id=?", fixture.repair());
        else {
            long foreign = jdbc.queryForObject("INSERT INTO talleres(nombre) VALUES('Foreign relationship fixture') RETURNING id", Long.class);
            long customer = jdbc.queryForObject("INSERT INTO clientes(nombre,apellido,telefono,taller_id) VALUES('Foreign','Customer','00000000',?) RETURNING id", Long.class, foreign);
            if (change.equals("foreign-customer")) jdbc.update("UPDATE equipos SET cliente_id=? WHERE id=?", customer, fixture.equipment());
            else {
                long equipment = jdbc.queryForObject("INSERT INTO equipos(marca,modelo,cliente_id,taller_id) VALUES('Foreign','Equipment',?,?) RETURNING id", Long.class, customer, foreign);
                jdbc.update("UPDATE reparaciones SET equipo_id=? WHERE id=?", equipment, fixture.repair());
            }
        }
        var before = event();
        for (var request : java.util.List.of(get(route()), post(route() + "/reintentos"))) {
            mvc.perform(request.header("Authorization", bearer())).andExpect(status().isOk())
                    .andExpect(jsonPath("$.estado").value("FALLO_PREVIO")).andExpect(jsonPath("$.reintentable").value(false));
        }
        assertThat(event()).isEqualTo(before);
    }

    @ParameterizedTest @CsvSource({"FALLO_PREVIO,9,false", "FALLO_PREVIO,10,false", "FALLO_PREVIO,9,true", "SIN_EMAIL,10,false"})
    void capAndBackoffArePreserved(String state, int attempts, boolean future) throws Exception {
        state(state, attempts);
        if (future) jdbc.update("UPDATE " + TABLE + " SET available_at=clock_timestamp()+INTERVAL '1 hour' WHERE reparacion_id=?", fixture.repair());
        var before = event();
        boolean eligible = attempts < 10 && !future;
        mvc.perform(post(route() + "/reintentos").header("Authorization", bearer())).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value(eligible ? "PENDIENTE" : state))
                .andExpect(jsonPath("$.reintentable").value(false));
        var after = event();
        assertThat(after.get("attempt_count")).isEqualTo(before.get("attempt_count"));
        assertThat(after.get("available_at")).isEqualTo(before.get("available_at"));
        if (!eligible) assertThat(after).isEqualTo(before);
    }

    @ParameterizedTest @ValueSource(strings = {"PENDIENTE", "EN_CURSO", "ACEPTADO", "INCIERTO"})
    void nonRetryableStatesRemainByteStableEvenWhenLeaseExpired(String state) throws Exception {
        state(state, state.equals("PENDIENTE") ? 0 : 1);
        if (state.equals("EN_CURSO")) jdbc.update("UPDATE " + TABLE + " SET lease_until=clock_timestamp()-INTERVAL '1 second',updated_at=clock_timestamp()-INTERVAL '2 seconds' WHERE reparacion_id=?", fixture.repair());
        var before = event();
        mvc.perform(get(route()).header("Authorization", bearer())).andExpect(status().isOk()).andExpect(jsonPath("$.estado").value(state));
        mvc.perform(post(route() + "/reintentos").header("Authorization", bearer())).andExpect(status().isOk()).andExpect(jsonPath("$.estado").value(state));
        assertThat(event()).isEqualTo(before);
    }

    @Test
    void repeatAndConcurrentRetriesDoNotRefreshOrDuplicateTheEvent() throws Exception {
        state("SIN_EMAIL", 0);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<?>[] pending = new Future<?>[2];
            tx(() -> {
                jdbc.queryForList("SELECT id FROM reparaciones WHERE id=? FOR UPDATE", fixture.repair());
                pending[0] = pool.submit(this::retryHttp);
                pending[1] = pool.submit(this::retryHttp);
                awaitLock("%reparaciones%FOR UPDATE%", 2);
                return null;
            }, false);
            for (var request : pending) assertThat(request.get(8, TimeUnit.SECONDS)).isEqualTo("PENDIENTE");
        }
        var first = event();
        assertThat(retryHttp()).isEqualTo("PENDIENTE");
        assertThat(event()).isEqualTo(first);
        assertThat(first.get("attempt_count")).isEqualTo(0);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM " + TABLE + " WHERE reparacion_id=?", Long.class, fixture.repair())).isEqualTo(1);
    }

    @Test
    void getStartsReadOnlyReadCommittedBeforeWorkshopAdmission() throws Exception {
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
            assertThat(jdbc.queryForObject("SHOW transaction_isolation", String.class)).isEqualTo("read committed");
            assertThat(jdbc.queryForObject("SHOW transaction_read_only", String.class)).isEqualTo("on");
            return call.callRealMethod();
        }).when(tenant).currentTallerId();
        mvc.perform(get(route()).header("Authorization", bearer())).andExpect(status().isOk());
    }

    @Test
    void physicalRollbackDiscardsRequeueAndIndependentConnectionSeesOnlyCommittedState() {
        state("SIN_EMAIL", 0);
        var before = event();
        tx(() -> {
            try { assertThat(retryHttp()).isEqualTo("PENDIENTE"); }
            catch (Exception failure) { throw new AssertionError(failure); }
            assertThat(observer().queryForObject("SELECT estado FROM " + TABLE + " WHERE reparacion_id=?", String.class, fixture.repair())).isEqualTo("SIN_EMAIL");
            throw new RollbackFixture();
        }, true);
        assertThat(event()).isEqualTo(before);
    }

    @Test
    void retryWaitsForEventThenUsesFreshClockAndCurrentEmail() throws Exception {
        state("FALLO_PREVIO", 2);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<?>[] pending = new Future<?>[1];
            tx(() -> {
                jdbc.queryForList("SELECT id FROM " + TABLE + " WHERE reparacion_id=? FOR UPDATE", fixture.repair());
                pending[0] = pool.submit(this::retryHttp);
                awaitLock("%reparacion_email_eventos%FOR UPDATE%", 1);
                jdbc.update("UPDATE clientes SET email=NULL WHERE id=?", fixture.customer());
                return null;
            }, false);
            assertThat(pending[0].get(8, TimeUnit.SECONDS)).isEqualTo("FALLO_PREVIO");
        }
        assertThat(event().get("attempt_count")).isEqualTo(2);
    }

    @Test
    void databaseTimeIsEvaluatedAfterTheActualEventLockWait() throws Exception {
        state("FALLO_PREVIO", 2);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<?>[] pending = new Future<?>[1];
            Timestamp released = tx(() -> {
                jdbc.queryForList("SELECT id FROM " + TABLE + " WHERE reparacion_id=? FOR UPDATE", fixture.repair());
                pending[0] = pool.submit(this::retryHttp);
                awaitLock("%reparacion_email_eventos%FOR UPDATE%", 1);
                Timestamp now = jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class);
                jdbc.update("UPDATE " + TABLE + " SET available_at=? WHERE reparacion_id=?", now, fixture.repair());
                return now;
            }, false);
            assertThat(pending[0].get(8, TimeUnit.SECONDS)).isEqualTo("PENDIENTE");
            assertThat((Timestamp) event().get("updated_at")).isAfterOrEqualTo(released);
            assertThat(event().get("available_at")).isEqualTo(released);
        }
    }

    @Test
    void workerClaimDuringRepairLockWaitCannotBeOverwrittenByRetry() throws Exception {
        state("FALLO_PREVIO", 2);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<?>[] pending = new Future<?>[1];
            tx(() -> {
                jdbc.queryForList("SELECT id FROM reparaciones WHERE id=? FOR UPDATE", fixture.repair());
                pending[0] = pool.submit(this::retryHttp);
                awaitLock("%reparaciones%FOR UPDATE%", 1);
                var claim = store.claimNext();
                assertThat(claim).isNotNull();
                assertThat(claim.repairId()).isEqualTo(fixture.repair());
                return null;
            }, false);
            assertThat(pending[0].get(8, TimeUnit.SECONDS)).isEqualTo("EN_CURSO");
        }
        assertThat(event().get("attempt_count")).isEqualTo(3);
    }

    @Test
    void deleteDuringRepairLockWaitReturnsNotFoundWithoutOrphanEvent() throws Exception {
        state("SIN_EMAIL", 0);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<?>[] pending = new Future<?>[1];
            tx(() -> {
                jdbc.queryForList("SELECT id FROM reparaciones WHERE id=? FOR UPDATE", fixture.repair());
                pending[0] = pool.submit(() -> mvc.perform(post(route() + "/reintentos").header("Authorization", bearer()))
                        .andExpect(status().isNotFound()));
                awaitLock("%reparaciones%FOR UPDATE%", 1);
                jdbc.update("DELETE FROM reparaciones WHERE id=?", fixture.repair());
                return null;
            }, false);
            pending[0].get(8, TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM " + TABLE + " WHERE reparacion_id=?", Long.class, fixture.repair())).isZero();
    }

    @Test
    void closureAdmissionRefusesBeforeRepairLocksAndLeavesEventUntouched() {
        state("SIN_EMAIL", 0);
        var before = event();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            tx(() -> {
                gate.lockExclusive(fixture.workshop());
                jdbc.queryForList("SELECT id FROM reparaciones WHERE id=? FOR UPDATE", fixture.repair());
                var pending = pool.submit(() -> mvc.perform(post(route() + "/reintentos").header("Authorization", bearer()))
                        .andExpect(status().isServiceUnavailable()));
                try { pending.get(4, TimeUnit.SECONDS); } catch (Exception failure) { throw new AssertionError(failure); }
                return null;
            }, false);
        }
        assertThat(event()).isEqualTo(before);
    }

    @Test
    void admittedRetryFinishesBeforeClosureCanAcquireExclusiveAdmission() throws Exception {
        state("SIN_EMAIL", 0);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<?>[] pending = new Future<?>[2];
            tx(() -> {
                jdbc.queryForList("SELECT id FROM " + TABLE + " WHERE reparacion_id=? FOR UPDATE", fixture.repair());
                pending[0] = pool.submit(this::retryHttp);
                awaitLock("%reparacion_email_eventos%FOR UPDATE%", 1);
                pending[1] = pool.submit(this::closeWorkshop);
                awaitLock("%pg_advisory_xact_lock(%", 1);
                assertThat(pending[1].isDone()).isFalse();
                return null;
            }, false);
            assertThat(pending[0].get(8, TimeUnit.SECONDS)).isEqualTo("PENDIENTE");
            pending[1].get(8, TimeUnit.SECONDS);
        }
        assertThat(event().get("estado")).isEqualTo("PENDIENTE");
        assertThat(jdbc.queryForObject("SELECT cierre_estado FROM talleres WHERE id=?", String.class, fixture.workshop())).isEqualTo("RESTRINGIDO");
    }

    @Test
    void restrictedWorkshopCannotUseStatusOrRetryWithNewOwnerSession() throws Exception {
        String ownerEmail = jdbc.queryForObject("SELECT email FROM users WHERE id=?", String.class, fixture.user());
        closeWorkshop();
        String restricted = login(ownerEmail);
        for (var request : java.util.List.of(get(route()), post(route() + "/reintentos"))) {
            mvc.perform(request.header("Authorization", "Bearer " + restricted)).andExpect(status().isLocked())
                    .andExpect(jsonPath("$.code").value("CUENTA_EN_CIERRE"));
        }
    }

    private void enabled(boolean value) {
        ReflectionTestUtils.setField(statuses, "captureEnabled", value);
        ReflectionTestUtils.setField(statuses, "mailEnabled", value);
        ReflectionTestUtils.setField(statuses, "deliveryEnabled", value);
    }
    private void state(String state, int attempts) {
        jdbc.update("UPDATE " + TABLE + " SET estado=?,attempt_count=?,lease_token=?,lease_until=?,accepted_at=?,updated_at=clock_timestamp(),available_at=clock_timestamp()-INTERVAL '1 minute' WHERE reparacion_id=?",
                state, attempts, state.equals("EN_CURSO") ? UUID.randomUUID() : null,
                state.equals("EN_CURSO") ? Timestamp.from(java.time.Instant.now().plusSeconds(120)) : null,
                state.equals("ACEPTADO") ? Timestamp.from(java.time.Instant.now()) : null, fixture.repair());
    }
    private Map<String, Object> event() {
        return jdbc.queryForMap("SELECT *,xmin::text AS physical_version FROM " + TABLE + " WHERE reparacion_id=?", fixture.repair());
    }
    private String retryHttp() throws Exception {
        var response = mvc.perform(post(route() + "/reintentos").header("Authorization", bearer()))
                .andExpect(status().isOk()).andReturn().getResponse();
        return JSON.readTree(response.getContentAsString()).path("estado").asText();
    }
    private long user(long workshop, String role, String email) {
        return jdbc.queryForObject("INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version) VALUES('API fixture',?,?,?,?,true,true,0) RETURNING id",
                Long.class, email, passwords.encode(PASSWORD), role, workshop);
    }
    private JdbcTemplate observer() {
        return new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
    }
    private <T> T tx(Supplier<T> work, boolean rollback) {
        var transaction = new TransactionTemplate(manager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.setTimeout(8);
        try { return transaction.execute(status -> work.get()); }
        catch (RollbackFixture failure) { if (!rollback) throw failure; return null; }
    }
    private void awaitLock(String query, int count) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        int waiting = 0;
        do {
            waiting = observer().queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND wait_event_type='Lock' AND query LIKE ?", Integer.class, query);
            if (waiting >= count) break;
            try { Thread.sleep(10); } catch (InterruptedException failure) { Thread.currentThread().interrupt(); throw new AssertionError(failure); }
        } while (System.nanoTime() < deadline);
        assertThat(waiting).as("actual PostgreSQL row-lock wait").isGreaterThanOrEqualTo(count);
    }
    private static final class RollbackFixture extends RuntimeException {}
    private void closeWorkshop() {
        UUID closure = UUID.randomUUID();
        tx(() -> {
            gate.lockExclusive(fixture.workshop());
            var now = jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant();
            String hash = hex();
            jdbc.update("""
                    INSERT INTO cuenta_cierre_confirmaciones(token_hash,user_id,taller_id,token_version,session_hash,proposito,
                        operacion_id,cierre_referencia,cierre_version,creada_en,expira_en)
                    VALUES(?,?,?,0,?,'CERRAR',?,?,0,?,?)
                    """, hash, fixture.user(), fixture.workshop(), hex(), closure, closure, Timestamp.from(now), Timestamp.from(now.plusSeconds(120)));
            jdbc.update("UPDATE cuenta_cierre_confirmaciones SET usada_en=? WHERE token_hash=?", Timestamp.from(now), hash);
            var receipt = new WorkshopClosureStore(jdbc, Clock.fixed(now, ZoneOffset.UTC)).restrict(fixture.workshop(), fixture.user(), closure);
            jdbc.update("""
                    INSERT INTO cuenta_cierre_operaciones(operacion_id,taller_id,user_id,proposito,cierre_referencia,cierre_version,
                        request_digest,proof_hash,estado_resultante,politica,confirmado_en,reversible_hasta,eliminacion_prevista_en,registrada_en)
                    VALUES(?,?,?,'CERRAR',?,1,?,?,'RESTRINGIDO','ordenfix-cierre/1',?,?,?,?)
                    """, closure, fixture.workshop(), fixture.user(), closure, hex(), hash, Timestamp.from(receipt.confirmedAt()),
                    Timestamp.from(receipt.reversibleUntil()), Timestamp.from(receipt.deletionExpectedBy()), Timestamp.from(now));
            return null;
        }, false);
    }
    private static String hex() { return (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", ""); }

    private String login(String email) throws Exception {
        var response = mvc.perform(post("/api/auth/login").contentType(APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse();
        String token = JSON.readTree(response.getContentAsByteArray()).path("token").asText();
        assertThat(token).isNotBlank();
        return token;
    }

    private String route() { return "/api/reparaciones/" + fixture.repair() + "/notificacion-email"; }
    private String bearer() { return "Bearer " + fixture.token(); }
    private record Fixture(long workshop, long user, long customer, long equipment, long repair, String token) {}

    @TestConfiguration(proxyBeanMethods = false)
    static class NoScheduling {
        @Bean
        static BeanFactoryPostProcessor disableSchedulers() {
            return factory -> {
                String name = "org.springframework.context.annotation.internalScheduledAnnotationProcessor";
                if (factory.containsBeanDefinition(name)) ((BeanDefinitionRegistry) factory).removeBeanDefinition(name);
            };
        }
    }
}
