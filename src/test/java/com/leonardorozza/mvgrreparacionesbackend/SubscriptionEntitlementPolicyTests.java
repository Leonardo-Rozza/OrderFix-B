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
}
