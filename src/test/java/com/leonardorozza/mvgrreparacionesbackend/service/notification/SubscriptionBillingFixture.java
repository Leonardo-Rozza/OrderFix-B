package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoAuthorizedPaymentResponse;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoPreapprovalResponse;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.MercadoPagoApprovedPaymentEvidenceClient.ApprovedPaymentEvidence;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.MercadoPagoCheckoutStateService;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.MercadoPagoSubscriptionStateService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** A workshop with a current authorized preapproval, driven through the real state service. */
abstract class SubscriptionBillingFixture {
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected MercadoPagoCheckoutStateService checkout;
    @Autowired protected MercadoPagoSubscriptionStateService state;

    protected long workshop;
    protected long linkId;
    protected String preapproval;
    protected String reference;
    protected String ownerEmail;

    static void register(DynamicPropertyRegistry registry, PostgreSQLContainer database) {
        registry.add("spring.datasource.url", database::getJdbcUrl);
        registry.add("spring.datasource.username", database::getUsername);
        registry.add("spring.datasource.password", database::getPassword);
        registry.add("spring.datasource.driver-class-name", database::getDriverClassName);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.PostgreSQLDialect");
    }

    @BeforeEach
    void seedWorkshopWithACheckout() {
        String mark = UUID.randomUUID().toString();
        workshop = jdbc.queryForObject("INSERT INTO talleres(nombre,email_contacto) VALUES('Taller Sur',?) RETURNING id",
                Long.class, mark + "@contact.synthetic.invalid");
        jdbc.update("INSERT INTO suscripciones(taller_id,plan,estado) VALUES(?,'FREE','ACTIVA')", workshop);
        ownerEmail = mark + "@owner.synthetic.invalid";
        jdbc.update("INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version) "
                + "VALUES(?,?,'fixture-not-a-login','ADMIN',?,true,true,0)", mark, ownerEmail, workshop);
        var preparation = checkout.prepare(workshop);
        linkId = preparation.linkId();
        reference = preparation.externalReference();
        preapproval = "pre-" + mark;
        checkout.complete(linkId, preapprovalResponse("pending"));
        state.applyPreapproval(preapproval, preapprovalResponse("authorized"));
    }

    static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    void approve(String invoiceId, Instant billing, Instant approvedAt) {
        approve(invoiceId, billing, approvedAt, "payment-" + invoiceId);
    }

    void approve(String invoiceId, Instant billing, Instant approvedAt, String paymentId) {
        var invoice = invoice(invoiceId, "approved", "accredited", billing, paymentId);
        var evidence = new ApprovedPaymentEvidence(invoiceId, preapproval, reference, paymentId,
                approvedAt, new BigDecimal("24900.00"), "ARS");
        state.applyAuthorizedPayment(invoiceId, invoice, state.paymentContext(invoiceId, invoice), evidence);
    }

    void reject(String invoiceId, Instant billing, Instant modified) {
        var at = billing.atOffset(ZoneOffset.UTC);
        state.applyAuthorizedPayment(invoiceId, new MercadoPagoAuthorizedPaymentResponse(invoiceId, preapproval,
                reference, "ARS", new BigDecimal("24900.00"), "recycling", "rejected", 1, at, at,
                modified.atOffset(ZoneOffset.UTC), new MercadoPagoAuthorizedPaymentResponse.Payment(
                        "payment-" + invoiceId, "rejected", "cc_rejected")));
    }

    MercadoPagoAuthorizedPaymentResponse invoice(String id, String status, String detail, Instant billing,
                                                 String paymentId) {
        var at = billing.atOffset(ZoneOffset.UTC);
        return new MercadoPagoAuthorizedPaymentResponse(id, preapproval, reference, "ARS", new BigDecimal("24900.00"),
                "processed", status, 0, at, at, OffsetDateTime.now(ZoneOffset.UTC),
                new MercadoPagoAuthorizedPaymentResponse.Payment(paymentId, status, detail));
    }

    MercadoPagoPreapprovalResponse preapprovalResponse(String status) {
        return new MercadoPagoPreapprovalResponse(preapproval, status, "https://www.mercadopago.com.ar/checkout",
                reference, null, 1L, 2L, null, new MercadoPagoPreapprovalResponse.AutoRecurring(
                        new BigDecimal("24900.00"), "ARS"));
    }
}
