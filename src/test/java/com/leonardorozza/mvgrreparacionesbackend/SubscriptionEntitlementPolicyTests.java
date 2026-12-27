package com.leonardorozza.mvgrreparacionesbackend;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.SubscriptionEntitlementPolicy;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class SubscriptionEntitlementPolicyTests {

    private final SubscriptionEntitlementPolicy policy = new SubscriptionEntitlementPolicy();

    @Test
    void trialConcedeAccesoProAunqueElPlanSeaFree() {
        assertThat(policy.tieneAccesoPro(PlanType.FREE, EstadoSuscripcion.TRIAL)).isTrue();
    }

    @Test
    void proActivoSinEvidenciaNoConcedeAccesoPro() {
        assertThat(policy.tieneAccesoPro(PlanType.PRO, EstadoSuscripcion.ACTIVA)).isFalse();
    }

    @Test
    void freeActivoNoConcedeAccesoPro() {
        assertThat(policy.tieneAccesoPro(PlanType.FREE, EstadoSuscripcion.ACTIVA)).isFalse();
    }

    @Test
    void proVencidoNoConcedeAccesoPro() {
        assertThat(policy.tieneAccesoPro(PlanType.PRO, EstadoSuscripcion.VENCIDA)).isFalse();
    }

    @Test
    void proCanceladoNoConcedeAccesoPro() {
        assertThat(policy.tieneAccesoPro(PlanType.PRO, EstadoSuscripcion.CANCELADA)).isFalse();
    }

    private static final Instant NOW = Instant.parse("2026-12-17T15:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 17);

    private static Suscripcion trialEndingOn(LocalDate lastDay) {
        return Suscripcion.builder().id(1L).plan(PlanType.FREE).estado(EstadoSuscripcion.TRIAL)
                .fechaFinTrial(lastDay)
                .taller(com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller.builder()
                        .id(2L).activo(true).cierreEstado("ABIERTO").build())
                .build();
    }

    @Test
    void unTrialQueTerminoAyerEsFreeActivoSinEsperarAlCron() {
        var result = policy.resolve(trialEndingOn(TODAY.minusDays(1)), null, false, NOW, TODAY);
        assertThat(result.tieneAccesoPro()).isFalse();
        assertThat(result.plan()).isEqualTo(PlanType.FREE);
        assertThat(result.estado()).isEqualTo(EstadoSuscripcion.ACTIVA);
        assertThat(result.permiteReparaciones()).isTrue();
    }

    @Test
    void unTrialQueTerminaHoyOMasTardeSigueSiendoPro() {
        assertThat(policy.resolve(trialEndingOn(TODAY), null, false, NOW, TODAY).tieneAccesoPro()).isTrue();
        assertThat(policy.resolve(trialEndingOn(TODAY.plusDays(3)), null, false, NOW, TODAY).estado())
                .isEqualTo(EstadoSuscripcion.TRIAL);
    }

    @Test
    void unTrialSinFechaDeFinSeTrataComoVigente() {
        assertThat(policy.resolve(trialEndingOn(null), null, false, NOW, TODAY).tieneAccesoPro()).isTrue();
    }

    private static Suscripcion withCourtesy(PlanType plan, EstadoSuscripcion estado, LocalDate until,
                                            boolean active, String closure) {
        return Suscripcion.builder().id(1L).plan(plan).estado(estado).cortesiaProHasta(until)
                .taller(com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller.builder()
                        .id(2L).activo(active).cierreEstado(closure).build())
                .build();
    }

    @Test
    void courtesyGrantsWritableProOverAnOtherwiseVencidaSubscription() {
        var result = policy.resolve(withCourtesy(PlanType.PRO, EstadoSuscripcion.ACTIVA, TODAY, true, "ABIERTO"),
                null, false, NOW, TODAY);
        assertThat(result.tieneAccesoPro()).isTrue();
        assertThat(result.permiteReparaciones()).isTrue();
        assertThat(result.plan()).isEqualTo(PlanType.PRO);
        assertThat(result.estado()).isEqualTo(EstadoSuscripcion.ACTIVA);
        assertThat(result.cortesiaProHasta()).isEqualTo(TODAY);
    }

    @Test
    void courtesyOverridesFreeAndCancelledSubscriptions() {
        var free = policy.resolve(withCourtesy(PlanType.FREE, EstadoSuscripcion.ACTIVA, TODAY.plusDays(30), true, "ABIERTO"),
                null, false, NOW, TODAY);
        var cancelled = policy.resolve(withCourtesy(PlanType.PRO, EstadoSuscripcion.CANCELADA, TODAY, true, "ABIERTO"),
                null, false, NOW, TODAY);
        assertThat(free.tieneAccesoPro()).isTrue();
        assertThat(free.plan()).isEqualTo(PlanType.PRO);
        assertThat(cancelled.tieneAccesoPro()).isTrue();
        assertThat(cancelled.permiteReparaciones()).isTrue();
    }

    @Test
    void anExpiredCourtesyFallsBackToTheStoredSubscription() {
        var result = policy.resolve(withCourtesy(PlanType.PRO, EstadoSuscripcion.ACTIVA, TODAY.minusDays(1), true, "ABIERTO"),
                null, false, NOW, TODAY);
        assertThat(result.tieneAccesoPro()).isFalse();
        assertThat(result.estado()).isEqualTo(EstadoSuscripcion.VENCIDA);
        assertThat(result.permiteReparaciones()).isTrue();
        assertThat(result.cortesiaProHasta()).isNull();
    }

    @Test
    void courtesyNeverGrantsAnInactiveOrClosingWorkshop() {
        var inactive = policy.resolve(withCourtesy(PlanType.FREE, EstadoSuscripcion.ACTIVA, TODAY, false, "ABIERTO"),
                null, false, NOW, TODAY);
        var closing = policy.resolve(withCourtesy(PlanType.FREE, EstadoSuscripcion.ACTIVA, TODAY, true, "CERRANDO"),
                null, false, NOW, TODAY);
        for (var result : java.util.List.of(inactive, closing)) {
            assertThat(result.tieneAccesoPro()).isFalse();
            assertThat(result.cortesiaProHasta()).isNull();
        }
        assertThat(inactive.permiteReparaciones()).isFalse();
        assertThat(closing.permiteReparaciones()).isFalse();
    }

    @Test
    void aRestoredWorkshopKeepsItsCourtesy() {
        var restored = policy.resolve(withCourtesy(PlanType.FREE, EstadoSuscripcion.ACTIVA, TODAY, true, "ABIERTO"),
                null, true, NOW, TODAY);
        assertThat(restored.tieneAccesoPro()).isTrue();
        assertThat(restored.cortesiaProHasta()).isEqualTo(TODAY);
    }

    private static final Instant PAID_UNTIL = Instant.parse("2026-12-17T12:00:00Z");

    private static com.leonardorozza.mvgrreparacionesbackend.persistence.entity.SubscriptionProviderLink link(
            Suscripcion subscription, String status, Instant cancellationConfirmedAt) {
        var link = com.leonardorozza.mvgrreparacionesbackend.persistence.entity.SubscriptionProviderLink.builder()
                .id(3L).suscripcion(subscription).provider("MERCADO_PAGO").externalSubscriptionId("pre")
                .externalReference("ref").status(status).cancellationConfirmedAt(cancellationConfirmedAt)
                .current(true).build();
        subscription.setProPaidProviderLink(link);
        return link;
    }

    private static Suscripcion paid(EstadoSuscripcion estado) {
        return Suscripcion.builder().id(1L).plan(PlanType.PRO).estado(estado).mpPreapprovalId("pre")
                .mpExternalReference("ref").proPaidThrough(PAID_UNTIL)
                .taller(com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller.builder()
                        .id(2L).activo(true).cierreEstado("ABIERTO").build())
                .build();
    }

    @Test
    void aRenewingPaidTermKeepsProForExactlyThreeMoreDays() {
        var subscription = paid(EstadoSuscripcion.ACTIVA);
        var link = link(subscription, "authorized", null);
        var margin = java.time.Duration.ofDays(3);
        var last = policy.resolve(subscription, link, false, PAID_UNTIL.plus(margin).minusNanos(1), TODAY);
        assertThat(last.tieneAccesoPro()).isTrue();
        assertThat(last.accesoProHasta()).isEqualTo(PAID_UNTIL);
        var end = policy.resolve(subscription, link, false, PAID_UNTIL.plus(margin), TODAY);
        assertThat(end.tieneAccesoPro()).isFalse();
        assertThat(end.plan()).isEqualTo(PlanType.FREE);
        assertThat(end.estado()).isEqualTo(EstadoSuscripcion.ACTIVA);
    }

    @Test
    void aCancelledRenewalEndsExactlyOnThePaidDate() {
        var subscription = paid(EstadoSuscripcion.ACTIVA);
        var link = link(subscription, "canceled", PAID_UNTIL.minusSeconds(86_400));
        assertThat(policy.resolve(subscription, link, false, PAID_UNTIL.minusNanos(1), TODAY).tieneAccesoPro()).isTrue();
        assertThat(policy.resolve(subscription, link, false, PAID_UNTIL, TODAY).plan()).isEqualTo(PlanType.FREE);
    }

    @Test
    void theMarginNeverBlocksAWorkshopWhoseProWasAlreadyRemoved() {
        var subscription = paid(EstadoSuscripcion.VENCIDA);
        var link = link(subscription, "paused", null);
        var after = policy.resolve(subscription, link, false, PAID_UNTIL, TODAY);
        assertThat(after.plan()).isEqualTo(PlanType.FREE);
        assertThat(after.permiteReparaciones()).isTrue();
    }

    @Test
    void aPausedRenewalEndsOnThePaidDateAndPromisesNoMargin() {
        var subscription = paid(EstadoSuscripcion.ACTIVA);
        var link = link(subscription, "paused", null);
        var before = policy.resolve(subscription, link, false, PAID_UNTIL.minusNanos(1), TODAY);
        assertThat(before.tieneAccesoPro()).isTrue();
        assertThat(policy.resolve(subscription, link, false, PAID_UNTIL, TODAY).plan()).isEqualTo(PlanType.FREE);
        var rejected = com.leonardorozza.mvgrreparacionesbackend.persistence.entity.SubscriptionPayment.builder()
                .paymentStatus("rejected").build();
        assertThat(policy.renewalNotice(subscription, link, rejected, before, PAID_UNTIL.minusNanos(1)).margenHasta()).isNull();
    }

    /** Being behind on a payment is never worse than not having contracted. */
    @Test
    void anUnpaidOrPausedProKeepsTheFreeQuota() {
        var subscription = paid(EstadoSuscripcion.VENCIDA);
        var result = policy.resolve(subscription, link(subscription, "authorized", null), false,
                PAID_UNTIL.minusSeconds(60), TODAY);
        assertThat(result.tieneAccesoPro()).isFalse();
        assertThat(result.estado()).isEqualTo(EstadoSuscripcion.VENCIDA);
        assertThat(result.permiteReparaciones()).isTrue();
    }
}
