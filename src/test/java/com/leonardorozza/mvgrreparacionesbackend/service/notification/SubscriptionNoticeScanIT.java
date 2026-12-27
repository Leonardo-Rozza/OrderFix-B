package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/** Dated notices against the real schema; delivery uses a recording transport and no email leaves. */
@SpringBootTest(properties = {
        "spring.config.import=", "spring.config.additional-location=",
        "spring.config.location=optional:classpath:/application.properties",
        "mail.enabled=true", "API_KEY_RESEND=", "mail.from=OrdenFix <noreply@synthetic.invalid>",
        "ordenfix.suscripciones.email.enabled=true", "ordenfix.recovery.quarantine=false",
        "mercadopago.enabled=false", "mercadopago.checkout-enabled=false", "mercadopago.collector-id=1",
        "mercadopago.application-id=2", "mercadopago.amount=24900.00", "mercadopago.currency=ARS",
        "photos.private.enabled=false", "exports.jobs.enabled=false"})
@Testcontainers
@Import(SubscriptionNoticeScanIT.FakeDelivery.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SubscriptionNoticeScanIT extends SubscriptionBillingFixture {
    @Container static final PostgreSQLContainer PG = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("ordenfix_subscription_scan").withUsername("ordenfix").withPassword("fixture-owner");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        register(registry, PG);
    }

    static final class Recording implements SubscriptionEmailTransport {
        final List<Request> sent = new CopyOnWriteArrayList<>();

        @Override public Result send(Request request, Permit permit) {
            if (!permit.allows()) return Result.PRE_SEND_FAILURE;
            sent.add(request);
            return Result.ACCEPTED;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeDelivery {
        @Bean @Primary Recording recordingSubscriptionEmailTransport() { return new Recording(); }
    }

    @MockitoBean private SubscriptionEmailDispatcher dispatcher;
    @Autowired private SubscriptionNoticeScan scan;
    @Autowired private SubscriptionEmailWorker worker;
    @Autowired private Recording transport;
    @Autowired private SubscriptionEmailCapture capture;
    @Autowired private com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository subscriptions;
    @Autowired private org.springframework.transaction.PlatformTransactionManager manager;

    @BeforeEach
    void paidWorkshop() {
        approve("paid-" + workshop, now().minusSeconds(60), now().minusSeconds(60));
        // Earlier tests' workshops must not reach this scan.
        jdbc.update("UPDATE suscripciones SET estado='ACTIVA',pro_paid_through=NULL,pro_paid_provider_link_id=NULL "
                + "WHERE taller_id<>?", workshop);
        jdbc.update("DELETE FROM suscripcion_email_eventos");
        transport.sent.clear();
    }

    @Test
    void aCancelledRenewalIsRemindedOnceInItsLastThreeDays() {
        cancelled(Duration.ofDays(10));
        paidThrough(now().plus(Duration.ofDays(3)).plusSeconds(3600));
        assertThat(scanned()).isEmpty();

        paidThrough(now().plus(Duration.ofDays(2)));
        assertThat(scanned()).containsExactly("PRO_POR_TERMINAR");
        assertThat(scanned()).containsExactly("PRO_POR_TERMINAR");
        assertThat(delivered()).containsExactly("ACEPTADO");
        assertThat(transport.sent).hasSize(1);
    }

    @Test
    void aCancellationInsideTheLastThreeDaysGetsNoSecondNotice() {
        cancelled(Duration.ofHours(1));
        paidThrough(now().plus(Duration.ofDays(2)));
        assertThat(scanned()).isEmpty();
    }

    @Test
    void aCancelledTermEndsOnItsPaidDate() {
        cancelled(Duration.ofDays(20));
        paidThrough(now().minusSeconds(3600));
        assertThat(scanned()).containsExactly("PRO_TERMINADO");
        assertThat(scanned()).containsExactly("PRO_TERMINADO");
    }

    @Test
    void aPausedTermEndsOnItsPaidDate() {
        jdbc.update("UPDATE subscription_provider_links SET status='paused' WHERE is_current AND suscripcion_id="
                + "(SELECT id FROM suscripciones WHERE taller_id=?)", workshop);
        paidThrough(now().plusSeconds(3600));
        assertThat(scanned()).isEmpty();
        paidThrough(now().minusSeconds(3600));
        assertThat(scanned()).containsExactly("PRO_TERMINADO");
    }

    /** Closing the account sent no email about this end, and a restored workshop still has its paid days. */
    @Test
    void aTermWhoseRenewalWasStoppedByClosingIsRemindedAndEndsOnItsPaidDate() {
        paidThrough(now().plus(Duration.ofDays(2)));
        withoutGuards(() -> jdbc.update("INSERT INTO cuenta_cierre_efectos(efecto_id,operacion_id,cierre_referencia,"
                + "taller_id,usuario_id,tipo,link_id,expected_external_reference,estado,available_at,created_at) "
                + "VALUES(gen_random_uuid(),gen_random_uuid(),gen_random_uuid(),?,1,'CANCELAR_RENOVACION',?,"
                + "'ofx-fixture','PENDIENTE',now(),now())", workshop, linkId));
        assertThat(scanned()).containsExactly("PRO_POR_TERMINAR");
        withoutGuards(() -> paidThrough(now().minusSeconds(3600)));
        assertThat(scanned()).containsExactlyInAnyOrder("PRO_POR_TERMINAR", "PRO_TERMINADO");
    }

    /** A real closing goes through its own service, which has its tests. */
    private void withoutGuards(Runnable fixture) {
        new org.springframework.transaction.support.TransactionTemplate(manager).executeWithoutResult(status -> {
            jdbc.execute("SET LOCAL session_replication_role=replica");
            fixture.run();
        });
    }

    @Test
    void aRenewingTermEndsOnlyAfterTheMargin() {
        paidThrough(now().minus(Duration.ofDays(3)).plusSeconds(3600));
        assertThat(scanned()).isEmpty();
        paidThrough(now().minus(Duration.ofDays(3)).minusSeconds(3600));
        assertThat(scanned()).containsExactly("PRO_TERMINADO");
    }

    @Test
    void aTermThatEndedMoreThanSevenDaysAgoIsNotAnnounced() {
        paidThrough(now().minus(Duration.ofDays(10)).minusSeconds(3600));
        assertThat(scanned()).isEmpty();
    }

    @Test
    void courtesyAndRefundsGetNoEndNotice() {
        paidThrough(now().minus(Duration.ofDays(4)));
        courtesy(today().plusDays(5));
        assertThat(scanned()).isEmpty();

        courtesy(null);
        jdbc.update("UPDATE subscription_payments SET payment_status='refunded' WHERE external_authorized_payment_id=?",
                "paid-" + workshop);
        assertThat(scanned()).isEmpty();
    }

    @Test
    void aTrialIsRemindedInItsLastThreeDaysToAVerifiedOwner() {
        trialEnding(today().plusDays(4));
        assertThat(scanned()).isEmpty();

        trialEnding(today().plusDays(3));
        jdbc.update("UPDATE users SET email_verificado=false WHERE taller_id=?", workshop);
        assertThat(scanned()).isEmpty();

        jdbc.update("UPDATE users SET email_verificado=true WHERE taller_id=?", workshop);
        assertThat(scanned()).containsExactly("PRUEBA_POR_TERMINAR");
        assertThat(scanned()).containsExactly("PRUEBA_POR_TERMINAR");
        assertThat(delivered()).containsExactly("ACEPTADO");
        assertThat(transport.sent).singleElement()
                .satisfies(request -> assertThat(request.notice().fecha()).isEqualTo(today().plusDays(3)));
    }

    @Test
    void staleNoticesAreDiscardedBeforeSending() {
        cancelled(Duration.ofDays(10));
        paidThrough(now().plus(Duration.ofDays(2)));
        scan.scan();
        paidThrough(now().plus(Duration.ofDays(30)));
        assertThat(delivered()).containsExactly("DESCARTADO");

        jdbc.update("DELETE FROM suscripcion_email_eventos");
        paidThrough(now().minusSeconds(3600));
        scan.scan();
        courtesy(today());
        assertThat(delivered()).containsExactly("DESCARTADO");

        jdbc.update("DELETE FROM suscripcion_email_eventos");
        courtesy(null);
        trialEnding(today().plusDays(1));
        scan.scan();
        courtesy(today().plusDays(10));
        assertThat(delivered()).containsExactly("DESCARTADO");
        assertThat(transport.sent).isEmpty();
    }

    /** The paid days belong to the previous subscription until the new one charges. */
    @Test
    void aRenewalStartedAgainKeepsThePaidDaysAndItsNotices() {
        cancelled(Duration.ofDays(10));
        paidThrough(now().plus(Duration.ofDays(2)));
        openAgain();
        assertThat(scanned()).containsExactly("PRO_POR_TERMINAR");
        assertThat(delivered()).containsExactly("ACEPTADO");

        // Never confirmed: Mercado Pago drops it, and nobody cancelled a renewal.
        state.applyPreapproval(preapproval, preapprovalResponse("cancelled"));
        assertThat(scanned()).containsExactly("PRO_POR_TERMINAR");

        jdbc.update("DELETE FROM suscripcion_email_eventos");
        openAgain();
        state.applyPreapproval(preapproval, preapprovalResponse("authorized"));
        assertThat(scanned()).isEmpty();
        approve("again-" + workshop, now().minusSeconds(5), now().minusSeconds(5));
        assertThat(scanned()).containsExactly("PAGO_RECIBIDO");
        assertThat(jdbc.queryForObject("SELECT pro_paid_provider_link_id FROM suscripciones WHERE taller_id=?",
                Long.class, workshop)).isEqualTo(linkId);
    }

    private void openAgain() {
        var prepared = checkout.prepare(workshop);
        linkId = prepared.linkId();
        reference = prepared.externalReference();
        preapproval = "pre-" + java.util.UUID.randomUUID();
        checkout.complete(linkId, preapprovalResponse("pending"));
        state.applyPreapproval(preapproval, preapprovalResponse("pending"));
    }

    @Test
    void theNewPriceIsAnnouncedOnceBeforeItsFirstChargeAndNotAfterCancelling() {
        priceChanging();
        priceChanging();
        assertThat(delivered()).containsExactly("ACEPTADO");
        assertThat(transport.sent).singleElement().satisfies(request -> {
            assertThat(request.notice().monto()).isEqualByComparingTo("24900.00");
            assertThat(request.notice().fecha()).isEqualTo(today().plusDays(20));
        });

        jdbc.update("DELETE FROM suscripcion_email_eventos");
        priceChanging();
        cancelled(Duration.ZERO);
        assertThat(delivered()).containsExactly("DESCARTADO");
        assertThat(transport.sent).hasSize(1);
    }

    private void priceChanging() {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            var subscription = subscriptions.findByTallerId(workshop).orElseThrow();
            subscription.setMpNextPaymentAt(today().plusDays(20).atTime(12, 0)
                    .atZone(ZoneId.of("America/Argentina/Buenos_Aires")).toInstant());
            capture.priceChanging(subscription, linkId, new java.math.BigDecimal("24900.00"), "ARS");
        });
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneId.of("America/Argentina/Buenos_Aires"));
    }

    private void cancelled(Duration ago) {
        jdbc.update("UPDATE subscription_provider_links SET status='canceled',cancellation_confirmed_at=? WHERE id=?",
                Timestamp.from(now().minus(ago)), linkId);
    }

    private void paidThrough(Instant instant) {
        jdbc.update("UPDATE suscripciones SET pro_paid_through=? WHERE taller_id=?", Timestamp.from(instant), workshop);
    }

    private void courtesy(LocalDate until) {
        jdbc.update("UPDATE suscripciones SET cortesia_pro_hasta=?,cortesia_pro_motivo=? WHERE taller_id=?",
                until, until == null ? null : "fixture", workshop);
    }

    private void trialEnding(LocalDate lastDay) {
        jdbc.update("UPDATE suscripciones SET estado='TRIAL',fecha_fin_trial=?,pro_paid_through=NULL,"
                + "pro_paid_provider_link_id=NULL WHERE taller_id=?", lastDay, workshop);
    }

    private List<String> scanned() {
        scan.scan();
        return jdbc.queryForList("SELECT tipo FROM suscripcion_email_eventos WHERE taller_id=?", String.class, workshop);
    }

    private List<String> delivered() {
        while (worker.runNext()) {
            // Drain.
        }
        return jdbc.queryForList("SELECT estado FROM suscripcion_email_eventos WHERE taller_id=?", String.class, workshop);
    }
}
