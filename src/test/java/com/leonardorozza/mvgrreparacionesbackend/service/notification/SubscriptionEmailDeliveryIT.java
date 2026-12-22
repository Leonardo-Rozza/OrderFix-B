package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;
import com.leonardorozza.mvgrreparacionesbackend.service.email.SubscriptionEmailType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.leonardorozza.mvgrreparacionesbackend.service.email.SubscriptionEmailType.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Real state service, Flyway schema and outbox with a recording transport: no provider is called and no email
 * leaves. The dispatcher thread is replaced so every delivery here is explicit.
 */
@SpringBootTest(properties = {
        "spring.config.import=", "spring.config.additional-location=",
        "spring.config.location=optional:classpath:/application.properties",
        "mail.enabled=true", "API_KEY_RESEND=", "mail.from=OrdenFix <noreply@synthetic.invalid>", "ordenfix.suscripciones.email.enabled=true",
        "ordenfix.recovery.quarantine=false", "mercadopago.enabled=false", "mercadopago.checkout-enabled=false",
        "mercadopago.collector-id=1", "mercadopago.application-id=2", "mercadopago.amount=24900.00",
        "mercadopago.currency=ARS", "photos.private.enabled=false", "exports.jobs.enabled=false"})
@Testcontainers
@Import(SubscriptionEmailDeliveryIT.FakeDelivery.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SubscriptionEmailDeliveryIT extends SubscriptionBillingFixture {
    @Container static final PostgreSQLContainer PG = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("ordenfix_subscription_email").withUsername("ordenfix").withPassword("fixture-owner");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        register(registry, PG);
    }

    static final class Recording implements SubscriptionEmailTransport {
        final List<Request> sent = new CopyOnWriteArrayList<>();
        volatile Result result = Result.ACCEPTED;
        volatile CountDownLatch hold;

        @Override public Result send(Request request, Permit permit) {
            if (!permit.allows()) return Result.PRE_SEND_FAILURE;
            sent.add(request);
            var latch = hold;
            if (latch != null) {
                try { latch.await(5, TimeUnit.SECONDS); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            }
            return result;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeDelivery {
        @Bean @Primary Recording recordingSubscriptionEmailTransport() { return new Recording(); }
    }

    @MockitoBean private SubscriptionEmailDispatcher dispatcher;
    @Autowired private Recording transport;
    @Autowired private SubscriptionEmailWorker worker;
    @Autowired private PlatformTransactionManager manager;

    @BeforeEach
    void emptyOutbox() {
        jdbc.update("DELETE FROM suscripcion_email_eventos WHERE taller_id<>?", workshop);
        transport.sent.clear();
        transport.result = SubscriptionEmailTransport.Result.ACCEPTED;
        transport.hold = null;
    }

    @Test
    void reapplyingAnApprovedInvoiceRecordsAndSendsOneEmail() {
        Instant approved = now().minusSeconds(60);
        approve("one-" + workshop, approved, approved);
        approve("one-" + workshop, approved, approved);
        state.applyPreapproval(preapproval, preapprovalResponse("authorized"));

        assertThat(types()).containsExactly(PRO_ACTIVADO);
        verify(dispatcher, atLeastOnce()).queued(any());
        assertThat(worker.runNext()).isTrue();
        assertThat(worker.runNext()).isFalse();
        assertThat(transport.sent).singleElement().satisfies(request -> {
            assertThat(request.recipient()).isEqualTo(ownerEmail);
            assertThat(request.notice().tipo()).isEqualTo(PRO_ACTIVADO);
            assertThat(request.notice().taller()).isEqualTo("Taller Sur");
            assertThat(request.notice().monto()).isEqualByComparingTo("24900.00");
        });
        assertThat(states()).containsExactly("ACEPTADO");
    }

    @Test
    void twoConcurrentWorkersSendOnce() throws Exception {
        Instant approved = now().minusSeconds(60);
        approve("two-" + workshop, approved, approved);
        transport.hold = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(worker::runNext);
            var second = executor.submit(worker::runNext);
            Thread.sleep(500);
            transport.hold.countDown();
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        }
        assertThat(transport.sent).hasSize(1);
    }

    @Test
    void aRolledBackPaymentLeavesNoEvent() {
        Instant approved = now().minusSeconds(60);
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            approve("rollback-" + workshop, approved, approved);
            assertThat(types()).containsExactly(PRO_ACTIVADO);
            status.setRollbackOnly();
        });
        assertThat(types()).isEmpty();
        verify(dispatcher, never()).queued(any());
    }

    @Test
    void oldInvoicesAreNeverAnnounced() {
        Instant approved = now().minus(Duration.ofDays(8));
        approve("old-" + workshop, approved, approved);
        reject("old-rejected-" + workshop, approved.plusSeconds(1), approved.plusSeconds(1));
        assertThat(types()).isEmpty();
    }

    @Test
    void aRejectionThenApprovalOfTheSameInvoiceAnnouncesBothOnce() {
        Instant first = now().minus(Duration.ofDays(6));
        approve("first-" + workshop, first, first);
        Instant billing = now().minusSeconds(120);
        String retried = "retried-" + workshop;
        reject(retried, billing, now().minusSeconds(90));
        reject(retried, billing, now().minusSeconds(80));
        assertThat(types()).containsExactly(PRO_ACTIVADO, COBRO_RECHAZADO);
        assertThat(jdbc.queryForObject("SELECT fecha_referencia IS NOT NULL FROM suscripcion_email_eventos WHERE tipo='COBRO_RECHAZADO'",
                Boolean.class)).isTrue();

        approve(retried, billing, now().minusSeconds(30));
        assertThat(types()).containsExactly(PRO_ACTIVADO, COBRO_RECHAZADO, PRO_RECUPERADO);
        Instant next = now().minusSeconds(5);
        approve("next-" + workshop, next, next);
        assertThat(types()).containsExactly(PRO_ACTIVADO, COBRO_RECHAZADO, PRO_RECUPERADO, PAGO_RECIBIDO);

        // The rejection is no longer true once the retry was approved.
        for (int i = 0; i < 4; i++) assertThat(worker.runNext()).isTrue();
        assertThat(state("COBRO_RECHAZADO")).isEqualTo("DESCARTADO");
    }

    @Test
    void aRetryWithANewPaymentIsAcceptedOnlyWhileTheInvoiceWasRejected() {
        Instant billing = now().minus(Duration.ofDays(2));
        reject("in-retry", billing, billing);
        approve("in-retry", billing, now().minusSeconds(60), "payment-retry");
        assertThat(jdbc.queryForMap("SELECT external_payment_id, payment_status FROM subscription_payments"
                + " WHERE external_authorized_payment_id='in-retry'"))
                .containsEntry("external_payment_id", "payment-retry").containsEntry("payment_status", "approved");
        assertThatThrownBy(() -> jdbc.update("UPDATE subscription_payments SET external_payment_id='payment-other'"
                + " WHERE external_authorized_payment_id='in-retry'"))
                .hasMessageContaining("approved payment identity is immutable");
    }

    @Test
    void aCancelledRenewalIsAnnouncedOnce() {
        Instant approved = now().minusSeconds(60);
        approve("paid-" + workshop, approved, approved);
        state.applyLocalCancellation(workshop, state.cancellationState(workshop));
        state.applyLocalCancellation(workshop, state.cancellationState(workshop));
        state.applyPreapproval(preapproval, preapprovalResponse("canceled"));
        reject("after-cancel-" + workshop, now().minusSeconds(10), now().minusSeconds(10));
        assertThat(types()).containsExactly(PRO_ACTIVADO, RENOVACION_CANCELADA);
    }

    @Test
    void aRefusedSendIsRetriedLaterAndAnAmbiguousOneNever() {
        Instant approved = now().minusSeconds(60);
        approve("retry-" + workshop, approved, approved);
        transport.result = SubscriptionEmailTransport.Result.PRE_SEND_FAILURE;
        assertThat(worker.runNext()).isTrue();
        assertThat(states()).containsExactly("FALLO_PREVIO");
        assertThat(worker.runNext()).isFalse();
        assertThat(jdbc.queryForObject("SELECT available_at > clock_timestamp() + INTERVAL '30 seconds' FROM suscripcion_email_eventos",
                Boolean.class)).isTrue();

        jdbc.update("UPDATE suscripcion_email_eventos SET available_at=clock_timestamp()");
        transport.result = SubscriptionEmailTransport.Result.UNCERTAIN;
        assertThat(worker.runNext()).isTrue();
        assertThat(states()).containsExactly("INCIERTO");
        jdbc.update("UPDATE suscripcion_email_eventos SET available_at=clock_timestamp()");
        assertThat(worker.runNext()).isFalse();
        assertThat(transport.sent).hasSize(2);
    }

    @Test
    void aClosedWorkshopGetsNothing() {
        Instant approved = now().minusSeconds(60);
        approve("closed-" + workshop, approved, approved);
        jdbc.update("UPDATE talleres SET activo=false WHERE id=?", workshop);
        assertThat(worker.runNext()).isFalse();
        assertThat(states()).containsExactly("DESCARTADO");
        assertThat(transport.sent).isEmpty();
    }

    private List<SubscriptionEmailType> types() {
        return jdbc.queryForList("SELECT tipo FROM suscripcion_email_eventos WHERE taller_id=? ORDER BY created_at",
                String.class, workshop).stream().map(SubscriptionEmailType::valueOf).toList();
    }

    private List<String> states() {
        return jdbc.queryForList("SELECT estado FROM suscripcion_email_eventos WHERE taller_id=?", String.class, workshop);
    }

    private String state(String type) {
        return jdbc.queryForObject("SELECT estado FROM suscripcion_email_eventos WHERE taller_id=? AND tipo=?",
                String.class, workshop, type);
    }
}
