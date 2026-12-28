package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.*;
import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.*;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.*;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.*;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.*;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoPreapprovalResponse;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SubscriptionEntitlementServiceTest {
    private static final Instant EXPIRY = Instant.parse("2026-11-08T12:00:00Z");
    private final SubscriptionProviderLinkRepository links = mock(SubscriptionProviderLinkRepository.class);
    private final SuscripcionRepository subscriptions = mock(SuscripcionRepository.class);
    private final SubscriptionPaymentRepository payments = mock(SubscriptionPaymentRepository.class);
    private final WorkshopClosureEffects effects = mock(WorkshopClosureEffects.class);
    private final TenantService tenant = mock(TenantService.class);
    private final MutableClock clock = new MutableClock(EXPIRY.minusNanos(1));
    private final SubscriptionEntitlementService entitlements = new SubscriptionEntitlementService(
            links, payments, new SubscriptionEntitlementPolicy(), effects, clock, new com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar(clock, "America/Argentina/Buenos_Aires", java.time.ZoneOffset.UTC));
    private Suscripcion subscription;
    private SubscriptionProviderLink link;

    @AfterEach void clearOwner() { SecurityContextHolder.clearContext(); }

    @BeforeEach void setup() {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("owner", null, AuthorityUtils.createAuthorityList("ROLE_ADMIN")));
        subscription = Suscripcion.builder().id(5L).taller(Taller.builder().id(7L).emailContacto("test@synthetic.invalid").build())
                .plan(PlanType.PRO).estado(EstadoSuscripcion.ACTIVA).mpPreapprovalId("pre-1")
                .mpExternalReference("ref-1").proPaidThrough(EXPIRY).consumoMes("2026-11").reparacionesMes(1).build();
        link = SubscriptionProviderLink.builder().id(11L).suscripcion(subscription).provider("MERCADO_PAGO")
                .externalSubscriptionId("pre-1").externalReference("ref-1").status("canceled")
                .cancellationConfirmedAt(EXPIRY.minus(Duration.ofDays(3))).current(true).build();
        subscription.setProPaidProviderLink(link);
        when(links.findFirstBySuscripcionIdAndCurrentTrueOrderByIdDesc(5L)).thenReturn(Optional.of(link));
        when(subscriptions.findByTallerId(7L)).thenReturn(Optional.of(subscription));
        when(subscriptions.findByTallerIdForUpdate(7L)).thenReturn(Optional.of(subscription));
        when(links.findByIdForUpdate(11L)).thenReturn(Optional.of(link));
        when(tenant.currentTallerId()).thenReturn(7L);
    }

    @Test void cancellationDoesNotRevokeTheUnexpiredPaidTerm() {
        var result = entitlements.resolve(subscription);
        assertThat(result.tieneAccesoPro()).isTrue();
        assertThat(result.renovacionCancelada()).isTrue();
        assertThat(result.accesoProHasta()).isEqualTo(EXPIRY);
        verify(subscriptions, never()).save(any()); verify(links, never()).save(any());
    }

    @Test void exactExpiryIsFreeOnReadWithoutClearingDurableEvidenceOrWaitingForCron() {
        clock.now = EXPIRY;
        var result = entitlements.resolve(subscription);
        assertThat(result.tieneAccesoPro()).isFalse();
        assertThat(result.plan()).isEqualTo(PlanType.FREE);
        assertThat(result.estado()).isEqualTo(EstadoSuscripcion.ACTIVA);
        assertThat(result.permiteReparaciones()).isTrue();
        assertThat(result.accesoProHasta()).isEqualTo(EXPIRY);
        assertThat(subscription.getPlan()).isEqualTo(PlanType.PRO);
        assertThat(subscription.getProPaidThrough()).isEqualTo(EXPIRY);
        verify(subscriptions, never()).save(any());
    }

    @Test void featureGateDtoAndRepairLimitUseTheSameDeadline() {
        var features = new PlanFeatureService(subscriptions, tenant, entitlements);
        var dtoService = new SuscripcionService(subscriptions, tenant, entitlements, new com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar(clock, "America/Argentina/Buenos_Aires", java.time.ZoneOffset.UTC), new MercadoPagoProperties(), notices(), pricing());
        var limits = new PlanLimitService(subscriptions, entitlements, new com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar(clock, "America/Argentina/Buenos_Aires", java.time.ZoneOffset.UTC));
        ReflectionTestUtils.setField(dtoService, "freeMaxReparacionesMes", 1);
        ReflectionTestUtils.setField(limits, "freeMaxReparacionesMes", 1);
        assertThat(features.esPro(7L)).isTrue();
        assertThat(dtoService.miSuscripcion().limiteReparacionesMes()).isNull();
        clock.now = EXPIRY;
        var dto = dtoService.miSuscripcion();
        assertThat(dto.plan()).isEqualTo(PlanType.FREE);
        assertThat(dto.renovacionCancelada()).isTrue();
        assertThat(dto.accesoProHasta()).isEqualTo(EXPIRY);
        assertThat(dto.funciones().values()).containsOnly(false);
        assertThat(dto.limiteReparacionesMes()).isEqualTo(1);
        assertThatThrownBy(() -> features.requerir(PlanFeature.INVENTARIO)).isInstanceOf(PlanLimitException.class);
        assertThatThrownBy(() -> limits.registrarUsoReparacion(7L)).isInstanceOf(PlanLimitException.class);
        assertThat(subscription.getReparacionesMes()).isEqualTo(1);
    }

    @Test void planResponseExplainsALateOrRejectedRenewal() {
        var dtoService = new SuscripcionService(subscriptions, tenant, entitlements, new com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar(clock, "America/Argentina/Buenos_Aires", java.time.ZoneOffset.UTC), new MercadoPagoProperties(), notices(), pricing());
        link.setCancellationConfirmedAt(null); link.setStatus("authorized");
        var onTime = dtoService.miSuscripcion();
        assertThat(onTime.cobroRechazado()).isFalse();
        assertThat(onTime.margenHasta()).isNull();
        clock.now = EXPIRY;
        var late = dtoService.miSuscripcion();
        assertThat(late.plan()).isEqualTo(PlanType.PRO);
        assertThat(late.accesoProHasta()).isEqualTo(EXPIRY);
        assertThat(late.cobroRechazado()).isFalse();
        assertThat(late.margenHasta()).isEqualTo(EXPIRY.plus(Duration.ofDays(3)));
        subscription.setMpLastAuthorizedPaymentId("invoice-2");
        when(payments.findByProviderAndExternalAuthorizedPaymentId("MERCADO_PAGO", "invoice-2"))
                .thenReturn(Optional.of(SubscriptionPayment.builder().paymentStatus("rejected").build()));
        clock.now = EXPIRY.minus(Duration.ofDays(1));
        var rejected = dtoService.miSuscripcion();
        assertThat(rejected.cobroRechazado()).isTrue();
        assertThat(rejected.margenHasta()).isEqualTo(EXPIRY.plus(Duration.ofDays(3)));
        clock.now = EXPIRY.plus(Duration.ofDays(3));
        var ended = dtoService.miSuscripcion();
        assertThat(ended.cobroRechazado()).isTrue();
        assertThat(ended.margenHasta()).isNull();
        link.setCancellationConfirmedAt(EXPIRY); link.setStatus("canceled");
        assertThat(dtoService.miSuscripcion().cobroRechazado()).isFalse();
    }

    private SubscriptionRenewalNoticeService notices() {
        return new SubscriptionRenewalNoticeService(links, payments, new SubscriptionEntitlementPolicy(), clock);
    }

    @Test void expiredCancellationAllowsOrdinaryFreeRepairsBelowTheCap() {
        clock.now = EXPIRY; subscription.setReparacionesMes(0);
        var limits = new PlanLimitService(subscriptions, entitlements, new com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar(clock, "America/Argentina/Buenos_Aires", java.time.ZoneOffset.UTC));
        ReflectionTestUtils.setField(limits, "freeMaxReparacionesMes", 1);
        limits.registrarUsoReparacion(7L);
        assertThat(subscription.getReparacionesMes()).isEqualTo(1);
        assertThat(subscription.getProPaidThrough()).isEqualTo(EXPIRY);
    }

    @Test void checkoutWaitsForExactPaidExpiryThenStartsANewIndependentLink() {
        var checkout = checkoutService();
        // Cancelled here but never confirmed by Mercado Pago: a second subscription could charge twice.
        Instant confirmed = link.getCancellationConfirmedAt();
        link.setCancellationConfirmedAt(null);
        when(links.saveAndFlush(any())).thenAnswer(invocation -> {
            SubscriptionProviderLink created = invocation.getArgument(0);
            created.setId(12L); return created;
        });
        assertThatThrownBy(() -> checkout.prepare(7L)).isInstanceOf(ConflictException.class);
        verify(links, never()).saveAndFlush(any());
        link.setCancellationConfirmedAt(confirmed);
        clock.now = EXPIRY;
        var preparation = checkout.prepare(7L);
        assertThat(preparation.linkId()).isEqualTo(12L);
        assertThat(preparation.existing()).isFalse();
        assertThat(link.isCurrent()).isFalse();
        assertThat(subscription.getProPaidThrough()).isNull();
        assertThat(subscription.getProPaidProviderLink()).isNull();
        assertThat(link.getCancellationConfirmedAt()).isNotNull();
    }

    @Test void lateCheckoutAuthorizationCannotClearConfirmedCancellationOrReschedule() {
        when(links.findById(11L)).thenReturn(Optional.of(link));
        Instant confirmation = link.getCancellationConfirmedAt();
        checkoutService().complete(11L, new MercadoPagoPreapprovalResponse("pre-1", "authorized",
                "https://www.mercadopago.com.ar/checkout", "ref-1", null, 1L, 2L,
                EXPIRY.plusSeconds(100).atOffset(ZoneOffset.UTC), null));
        assertThat(link.getCancellationConfirmedAt()).isEqualTo(confirmation);
        assertThat(link.getStatus()).isEqualTo("canceled");
        assertThat(subscription.getMpStatus()).isEqualTo("canceled");
        assertThat(subscription.getMpNextPaymentAt()).isNull();
        assertThat(subscription.getProximoCobro()).isNull();
        assertThat(subscription.getProPaidThrough()).isEqualTo(EXPIRY);
    }

    private MercadoPagoCheckoutStateService checkoutService() {
        return new MercadoPagoCheckoutStateService(subscriptions, links, new MercadoPagoProperties(), clock,
                mock(WorkshopClosureGate.class), effects, entitlements, pricing(),
                new com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar(clock, "America/Argentina/Buenos_Aires", java.time.ZoneOffset.UTC));
    }

    private ProPricingService pricing() {
        return new ProPricingService(new MercadoPagoProperties(), links, mock(SubscriptionPaymentRepository.class),
                effects, clock);
    }

    @Test void locallyAbortedCheckoutAcknowledgementIsNotConfirmedProviderCancellation() {
        var checkout = checkoutService();
        link.setCancellationConfirmedAt(null); link.setExternalSubscriptionId(null);
        subscription.setMpPreapprovalId(null); subscription.setProPaidThrough(null);
        subscription.setProPaidProviderLink(null); subscription.setPlan(PlanType.FREE);
        when(links.findById(11L)).thenReturn(Optional.of(link));
        checkout.complete(11L, new MercadoPagoPreapprovalResponse("pre-1", "authorized",
                "https://www.mercadopago.com.ar/checkout", "ref-1", null, 1L, 2L, null, null));
        assertThat(link.getExternalSubscriptionId()).isEqualTo("pre-1");
        assertThat(link.getStatus()).isEqualTo("canceled");
        assertThat(subscription.getMpStatus()).isEqualTo("canceled");
        assertThat(subscription.getMpNextPaymentAt()).isNull();
        assertThat(link.getCancellationConfirmedAt()).isNull();
        assertThat(entitlements.resolve(subscription).renovacionCancelada()).isFalse();
    }

    @Test void closurePaidFenceDoesNotBlockOrdinaryTrialFreeOrExpiredFreeAfterRestoration() {
        when(effects.blocksRenewal(11L)).thenReturn(true);
        subscription.setPlan(PlanType.FREE); subscription.setEstado(EstadoSuscripcion.TRIAL);
        assertThat(entitlements.resolve(subscription).tieneAccesoPro()).isTrue();
        assertThat(entitlements.resolve(subscription).permiteReparaciones()).isTrue();
        subscription.setEstado(EstadoSuscripcion.ACTIVA);
        assertThat(entitlements.resolve(subscription).tieneAccesoPro()).isFalse();
        assertThat(entitlements.resolve(subscription).permiteReparaciones()).isTrue();
        subscription.setPlan(PlanType.PRO); clock.now = EXPIRY;
        assertThat(entitlements.resolve(subscription).plan()).isEqualTo(PlanType.FREE);
        assertThat(entitlements.resolve(subscription).permiteReparaciones()).isTrue();
        subscription.getTaller().setCierreEstado("RESTRINGIDO");
        assertThat(entitlements.resolve(subscription).permiteReparaciones()).isFalse();
    }

    @Test void unknownLegacyPlanCannotInventAPaidDeadline() {
        subscription.setProPaidThrough(null); subscription.setProPaidProviderLink(null);
        var result = entitlements.resolve(subscription);
        assertThat(result.tieneAccesoPro()).isFalse();
        assertThat(result.accesoProHasta()).isNull();
        assertThat(result.estado()).isEqualTo(EstadoSuscripcion.VENCIDA);
    }

    @Test void theNextSubscriptionCarriesThePaidDaysOnlyUntilTheirDate() {
        var current = SubscriptionProviderLink.builder().id(12L).suscripcion(subscription).provider("MERCADO_PAGO")
                .externalReference("ref-2").status("creating").current(true).build();
        subscription.setMpPreapprovalId(null); subscription.setMpExternalReference("ref-2");
        when(links.findFirstBySuscripcionIdAndCurrentTrueOrderByIdDesc(5L)).thenReturn(Optional.of(current));
        assertThat(entitlements.resolve(subscription).tieneAccesoPro()).isTrue();
        assertThat(entitlements.resolve(subscription).renovacionCancelada()).isTrue();
        assertThat(entitlements.resolve(subscription).accesoProHasta()).isEqualTo(EXPIRY);

        when(effects.blocksRenewal(12L)).thenReturn(true);
        assertThat(entitlements.resolve(subscription).tieneAccesoPro()).isTrue();
        when(effects.blocksRenewal(12L)).thenReturn(false);
        clock.now = EXPIRY;
        assertThat(entitlements.resolve(subscription).tieneAccesoPro()).isFalse();
        clock.now = EXPIRY.minusNanos(1);
        subscription.setProPaidProviderLink(null);
        assertThat(entitlements.resolve(subscription).tieneAccesoPro()).isFalse();
    }

    @ParameterizedTest @ValueSource(strings = {"RESTRINGIDO", "ELIMINADO", "UNKNOWN"})
    void closedWorkshopCannotUseAPreexistingPaidTerm(String closureState) {
        subscription.getTaller().setCierreEstado(closureState);
        var result = entitlements.resolve(subscription);
        assertThat(result.tieneAccesoPro()).isFalse();
        assertThat(result.permiteReparaciones()).isFalse();
    }

    /** Closing stops the next charges, not the days already paid; without a charge to wait for there is no margin. */
    @Test void aRestoredWorkshopKeepsThePaidDaysWithItsRenewalCancelled() {
        when(effects.blocksRenewal(11L)).thenReturn(true);
        assertThat(entitlements.resolve(subscription).tieneAccesoPro()).isTrue();
        assertThat(entitlements.resolve(subscription).renovacionCancelada()).isTrue();
        assertThat(entitlements.resolve(subscription).accesoProHasta()).isEqualTo(EXPIRY);
        clock.now = EXPIRY;
        assertThat(entitlements.resolve(subscription).plan()).isEqualTo(PlanType.FREE);
    }

    @Test void trialStillHasProWithoutFabricatedPaymentMetadata() {
        subscription.setPlan(PlanType.FREE); subscription.setEstado(EstadoSuscripcion.TRIAL);
        subscription.setProPaidThrough(null); subscription.setProPaidProviderLink(null);
        assertThat(entitlements.resolve(subscription).tieneAccesoPro()).isTrue();
        assertThat(entitlements.resolve(subscription).accesoProHasta()).isNull();
    }

    @Test void pausedAndRefundBlockedStatesDoNotRegainAccessFromTheCachedDeadline() {
        subscription.setEstado(EstadoSuscripcion.VENCIDA);
        assertThat(entitlements.resolve(subscription).tieneAccesoPro()).isFalse();
        assertThat(entitlements.resolve(subscription).permiteReparaciones()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
            "jdbc:h2:mem:fixture,false,true",
            "jdbc:h2:mem:fixture,true,false",
            "jdbc:h2:mem:fixture,,false",
            "jdbc:postgresql://127.0.0.1/fixture,true,false",
            "jdbc:postgresql://127.0.0.1/fixture,false,false",
            ",false,false"
    })
    void h2ClosureStubRequiresActualH2UrlAndExplicitFlywayOff(String datasourceUrl, String flyway, boolean expectedMock) {
        var environment = new MockEnvironment();
        if (datasourceUrl != null) environment.setProperty("spring.datasource.url", datasourceUrl);
        if (flyway != null) environment.setProperty("spring.flyway.enabled", flyway);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        WorkshopClosureEffects realEffects = new WorkshopClosureEffects(jdbc);
        try (var context = new AnnotationConfigApplicationContext()) {
            context.setEnvironment(environment);
            context.registerBean("realClosureEffects", WorkshopClosureEffects.class, () -> realEffects);
            context.register(IntegrationTestBase.H2ClosureFixture.class);
            context.refresh();
            var selected = context.getBean(WorkshopClosureEffects.class);
            assertThat(mockingDetails(selected).isMock()).isEqualTo(expectedMock);
            assertThat(context.containsBean("h2FixtureClosureEffects")).isEqualTo(expectedMock);
            if (!expectedMock) assertThat(selected).isSameAs(realEffects);
            // The same inherited reset hook resets only a Mockito fixture, never PostgreSQL's real authority.
            var fixture = new IntegrationTestBase() {};
            var proxyFactory = new ProxyFactory(selected);
            proxyFactory.setProxyTargetClass(true);
            Object proxy = proxyFactory.getProxy();
            ReflectionTestUtils.setField(fixture, "fixtureClosureEffects", proxy);
            if (expectedMock) {
                when(selected.blocksRenewal(11L)).thenReturn(true);
                assertThat(selected.blocksRenewal(11L)).isTrue();
            }
            ReflectionTestUtils.invokeMethod(fixture, "resetH2ClosureFixture");
            if (expectedMock) {
                verifyNoInteractions(selected);
                assertThat(selected.blocksRenewal(11L)).isFalse();
            }
            verifyNoInteractions(jdbc);
        }
    }

    private static final class MutableClock extends Clock {
        private Instant now;
        private MutableClock(Instant now) { this.now = now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
