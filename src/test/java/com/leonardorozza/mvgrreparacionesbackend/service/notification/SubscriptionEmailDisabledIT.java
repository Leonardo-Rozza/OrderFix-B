package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** With the flag off, billing behaves as before: no rows, nothing planned, nothing sent. */
@SpringBootTest(properties = {
        "spring.config.import=", "spring.config.additional-location=",
        "spring.config.location=optional:classpath:/application.properties",
        "mail.enabled=true", "API_KEY_RESEND=", "mail.from=OrdenFix <noreply@synthetic.invalid>",
        "ordenfix.suscripciones.email.enabled=false", "mercadopago.enabled=false",
        "mercadopago.checkout-enabled=false", "mercadopago.collector-id=1", "mercadopago.application-id=2",
        "mercadopago.amount=24900.00", "mercadopago.currency=ARS", "photos.private.enabled=false",
        "exports.jobs.enabled=false"})
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SubscriptionEmailDisabledIT extends SubscriptionBillingFixture {
    @Container static final PostgreSQLContainer PG = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("ordenfix_subscription_email_off").withUsername("ordenfix").withPassword("fixture-owner");

    @Autowired private SubscriptionEmailDispatcher dispatcher;
    @Autowired private SubscriptionEmailWorker worker;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        register(registry, PG);
    }

    @Test
    void billingLeavesNoRowsAndNoPlan() {
        Instant approved = now().minusSeconds(60);
        approve("off-" + workshop, approved, approved);
        reject("off-rejected-" + workshop, now().minusSeconds(30), now().minusSeconds(30));
        state.applyLocalCancellation(workshop, state.cancellationState(workshop));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM suscripcion_email_eventos", Long.class)).isZero();
        assertThat(dispatcher.hasPlannedPass()).isFalse();
        assertThat(worker.runNext()).isFalse();
    }
}
