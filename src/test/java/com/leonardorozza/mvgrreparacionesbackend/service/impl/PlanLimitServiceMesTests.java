package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.PlanLimitException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The FREE quota month is the Argentine one: it resets at 00:00 Buenos Aires, not at 21:00. */
class PlanLimitServiceMesTests {

    private final SuscripcionRepository subscriptions = mock(SuscripcionRepository.class);
    private final SubscriptionEntitlementService entitlements = mock(SubscriptionEntitlementService.class);
    private Suscripcion subscription;

    private PlanLimitService serviceAt(String utcInstant) {
        subscription = Suscripcion.builder().id(1L).plan(PlanType.FREE).estado(EstadoSuscripcion.ACTIVA)
                .consumoMes("2026-12").reparacionesMes(25).build();
        when(subscriptions.findByTallerId(7L)).thenReturn(Optional.of(subscription));
        when(entitlements.resolve(any())).thenReturn(new SubscriptionEntitlementPolicy.Entitlement(
                PlanType.FREE, EstadoSuscripcion.ACTIVA, null, false, false, true));
        var clock = Clock.fixed(Instant.parse(utcInstant), ZoneOffset.UTC);
        var service = new PlanLimitService(subscriptions, entitlements,
                new BusinessCalendar(clock, "America/Argentina/Buenos_Aires", ZoneOffset.UTC));
        ReflectionTestUtils.setField(service, "freeMaxReparacionesMes", 25);
        return service;
    }

    @Test
    void at2130OnTheLastArgentineDayOfTheMonthTheOldMonthStillCounts() {
        // 2026-12-31 21:30 in Buenos Aires = 2027-01-01 00:30 UTC.
        var service = serviceAt("2027-01-01T00:30:00Z");

        assertThatThrownBy(() -> service.registrarUsoReparacion(7L))
                .isInstanceOf(PlanLimitException.class)
                .extracting(e -> ((PlanLimitException) e).getCode()).isEqualTo("LIMITE_PLAN_ALCANZADO");
        assertThat(subscription.getConsumoMes()).isEqualTo("2026-12");
        assertThat(subscription.getReparacionesMes()).isEqualTo(25);
    }

    @Test
    void afterMidnightInBuenosAiresTheCounterStartsTheNewMonth() {
        // 2027-01-01 00:30 in Buenos Aires = 03:30 UTC.
        var service = serviceAt("2027-01-01T03:30:00Z");

        service.registrarUsoReparacion(7L);

        assertThat(subscription.getConsumoMes()).isEqualTo("2027-01");
        assertThat(subscription.getReparacionesMes()).isEqualTo(1);
    }
}
