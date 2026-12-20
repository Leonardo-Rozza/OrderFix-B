package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureGate;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The ready email counts as a customer notice once the provider accepted it: the notice is written in the same
 * transaction as the acceptance, once, only while the order is still COMPLETADO, and never makes the
 * acceptance wait. Real PostgreSQL, synthetic transport.
 */
@Testcontainers
class RepairReadyEmailNoticeIT {
    @Container static final PostgreSQLContainer PG = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("repair_email_notice").withUsername("fixture").withPassword("fixture-password")
            .withLabel("ordenfix.proof", "repair-ready-email-notice");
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

    @Test void anAcceptedEmailBecomesExactlyOneNoticeOfTheStateItSpokeAbout() {
        assertThat(run(RepairReadyEmailTransport.Result.ACCEPTED)).isTrue();

        assertThat(eventState()).isEqualTo("ACEPTADO");
        List<String> notices = jdbc.query("SELECT estado || '|' || canal || '|' || coalesce(usuario_id::text, 'sistema') || '|' || taller_id"
                + " FROM reparacion_avisos WHERE reparacion_id=?", (rs, n) -> rs.getString(1), fixture.repair());
        assertThat(notices).containsExactly("COMPLETADO|EMAIL|sistema|" + fixture.workshop());
        // Same kind of local time as the state timestamp, so the list sees it as "after entering the state".
        assertThat(jdbc.queryForObject("SELECT a.created_at >= r.estado_desde FROM reparacion_avisos a JOIN reparaciones r ON r.id=a.reparacion_id"
                + " WHERE a.reparacion_id=?", Boolean.class, fixture.repair())).isTrue();
        // Nothing left to claim: no second attempt can write a second notice.
        assertThat(run(RepairReadyEmailTransport.Result.ACCEPTED)).isFalse();
        assertThat(notices(fixture.repair())).isEqualTo(1);
    }

    @Test void anEmailThatWasNotAcceptedLeavesNoNotice() {
        for (var result : List.of(RepairReadyEmailTransport.Result.PRE_SEND_FAILURE, RepairReadyEmailTransport.Result.UNCERTAIN)) {
            reset();
            run(result);
            assertThat(eventState()).isNotEqualTo("ACEPTADO");
            assertThat(notices(fixture.repair())).as(result.name()).isZero();
        }
    }

    @Test void aCustomerWithoutEmailLeavesNoNotice() {
        jdbc.update("UPDATE clientes SET email=NULL WHERE id=?", fixture.customer());
        run(RepairReadyEmailTransport.Result.ACCEPTED);

        assertThat(eventState()).isEqualTo("SIN_EMAIL");
        assertThat(notices(fixture.repair())).isZero();
    }

    @Test void ifTheOrderLeftCompletadoWhileTheEmailWasInFlightTheAcceptanceStandsButNoNoticeIsWritten() {
        run(call -> {
            jdbc.update("UPDATE reparaciones SET estado='ENTREGADO' WHERE id=?", fixture.repair());
            return RepairReadyEmailTransport.Result.ACCEPTED;
        });

        assertThat(eventState()).isEqualTo("ACEPTADO");
        assertThat(notices(fixture.repair())).isZero();
    }

    @Test void aLockOnTheOrderNeverMakesTheAcceptanceWaitOrFail() throws Exception {
        AtomicReference<Connection> holder = new AtomicReference<>();
        long started = System.nanoTime();
        run(call -> {
            try {
                Connection other = source.getConnection();
                other.setAutoCommit(false);
                other.createStatement().execute("SELECT 1 FROM reparaciones WHERE id=" + fixture.repair() + " FOR UPDATE");
                holder.set(other); // an employee is editing the order right now
            } catch (java.sql.SQLException failure) { throw new AssertionError(failure); }
            return RepairReadyEmailTransport.Result.ACCEPTED;
        });
        long millis = (System.nanoTime() - started) / 1_000_000;
        holder.get().rollback();
        holder.get().close();

        assertThat(eventState()).isEqualTo("ACEPTADO");
        assertThat(millis).isLessThan(4_000); // the acknowledgement timeout is five seconds
        assertThat(notices(fixture.repair())).isZero(); // that moment's state change decides what the customer was told
    }

    @Test void aNoticeAlreadyThereIsNeverWrittenTwiceAndTheAcceptanceIsUntouched() {
        jdbc.update("INSERT INTO reparacion_avisos(taller_id,reparacion_id,estado,canal,created_at) VALUES(?,?,'COMPLETADO','EMAIL',CURRENT_TIMESTAMP)",
                fixture.workshop(), fixture.repair());

        run(RepairReadyEmailTransport.Result.ACCEPTED);

        assertThat(eventState()).isEqualTo("ACEPTADO");
        assertThat(notices(fixture.repair())).isEqualTo(1);
    }

    // ---------------------------------------------------------------------------------------------------------

    private void reset() {
        jdbc.execute("TRUNCATE TABLE reparacion_email_eventos");
        fixture = fixture();
    }

    private boolean run(RepairReadyEmailTransport.Result result) {
        return run(call -> result);
    }

    private boolean run(java.util.function.Function<RepairReadyEmailTransport.Request, RepairReadyEmailTransport.Result> send) {
        RepairReadyEmailTransport transport = mock(RepairReadyEmailTransport.class);
        when(transport.send(any(), any())).thenAnswer(call -> send.apply(call.getArgument(0)));
        var transactionalJdbc = new JdbcTemplate(source);
        var store = new RepairReadyEmailStore(transactionalJdbc, manager, new WorkshopClosureGate(transactionalJdbc));
        @SuppressWarnings("unchecked") ObjectProvider<RepairReadyEmailTransport> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(transport);
        return new RepairReadyEmailWorker(store, provider, true, true, true, "false").runNext();
    }

    private int notices(long repair) {
        return jdbc.queryForObject("SELECT count(*) FROM reparacion_avisos WHERE reparacion_id=?", Integer.class, repair);
    }

    private String eventState() {
        return jdbc.queryForObject("SELECT estado FROM reparacion_email_eventos WHERE id=?", String.class, fixture.event());
    }

    private Fixture fixture() {
        String identity = UUID.randomUUID().toString();
        long workshop = jdbc.queryForObject("INSERT INTO talleres(nombre) VALUES('Synthetic email notice') RETURNING id", Long.class);
        long customer = jdbc.queryForObject("INSERT INTO clientes(nombre,apellido,telefono,email,taller_id) VALUES('Synthetic','Customer',?,?,?) RETURNING id", Long.class,
                identity.substring(0, 18), identity + "@customer.synthetic.invalid", workshop);
        long equipment = jdbc.queryForObject("INSERT INTO equipos(marca,modelo,cliente_id,taller_id) VALUES('Synthetic','Fixture',?,?) RETURNING id", Long.class, customer, workshop);
        String tracking = identity.replace("-", "").substring(0, 20);
        long repair = jdbc.queryForObject("INSERT INTO reparaciones(descripcion_problema,estado,equipo_id,taller_id,codigo_seguimiento,estado_desde)"
                + " VALUES('Synthetic issue','COMPLETADO',?,?,?,?) RETURNING id", Long.class, equipment, workshop, tracking,
                Timestamp.valueOf(java.time.LocalDateTime.now().minusHours(2)));
        UUID event = UUID.randomUUID();
        jdbc.update("INSERT INTO reparacion_email_eventos(id,taller_id,reparacion_id,evento,estado,created_at) VALUES(?,?,?,'COMPLETADO','PENDIENTE',clock_timestamp())", event, workshop, repair);
        return new Fixture(event, workshop, repair, customer);
    }

    private record Fixture(UUID event, long workshop, long repair, long customer) { }
}
