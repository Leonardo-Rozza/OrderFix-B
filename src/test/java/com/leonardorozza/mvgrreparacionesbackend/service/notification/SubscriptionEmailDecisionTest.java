package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static com.leonardorozza.mvgrreparacionesbackend.service.email.SubscriptionEmailType.PAGO_RECIBIDO;
import static com.leonardorozza.mvgrreparacionesbackend.service.email.SubscriptionEmailType.PRO_RECUPERADO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SubscriptionEmailDecisionTest {
    private static final Instant PREVIOUS = Instant.parse("2026-10-08T12:00:00Z");
    private static final Instant PAID_UNTIL = Instant.parse("2026-11-08T12:00:00Z");

    private static SubscriptionEmailCapture.PreviousApproval previous(String status, String detail, boolean stopped) {
        return new SubscriptionEmailCapture.PreviousApproval(PREVIOUS, status, detail, stopped);
    }

    @Test
    void aRenewalInsideTheMarginIsOrdinaryAndAtItsEndIsARecovery() {
        var last = previous("approved", "accredited", false);
        Instant end = PAID_UNTIL.plus(Duration.ofDays(3));
        assertThat(SubscriptionEmailCapture.typeAfter(last, false, end.minusNanos(1))).isEqualTo(PAGO_RECIBIDO);
        assertThat(SubscriptionEmailCapture.typeAfter(last, false, end)).isEqualTo(PRO_RECUPERADO);
    }

    @Test
    void aCancelledPreviousTermEndedOnItsPaidDate() {
        var last = previous("approved", "accredited", true);
        assertThat(SubscriptionEmailCapture.typeAfter(last, false, PAID_UNTIL.minusNanos(1))).isEqualTo(PAGO_RECIBIDO);
        assertThat(SubscriptionEmailCapture.typeAfter(last, false, PAID_UNTIL)).isEqualTo(PRO_RECUPERADO);
    }

    @Test
    void aRenewalStartedAgainInTimeIsAnOrdinaryPayment() {
        var last = previous("approved", "accredited", true);
        Instant charged = PAID_UNTIL.plus(Duration.ofHours(6));
        assertThat(SubscriptionEmailCapture.typeAfter(last.followedBy(PAID_UNTIL.minusNanos(1)), false, charged))
                .isEqualTo(PAGO_RECIBIDO);
        assertThat(SubscriptionEmailCapture.typeAfter(last.followedBy(PAID_UNTIL), false, charged))
                .isEqualTo(PRO_RECUPERADO);
    }

    @Test
    void aRejectionOrARemovedPreviousTermMakesItARecovery() {
        assertThat(SubscriptionEmailCapture.typeAfter(previous("approved", "accredited", false), true, PREVIOUS))
                .isEqualTo(PRO_RECUPERADO);
        assertThat(SubscriptionEmailCapture.typeAfter(previous("refunded", "refunded", false), false, PREVIOUS))
                .isEqualTo(PRO_RECUPERADO);
        assertThat(SubscriptionEmailCapture.typeAfter(previous("charged_back", "reimbursed", false), false, PREVIOUS))
                .isEqualTo(PAGO_RECIBIDO);
    }

    private static Suscripcion subscription() {
        return Suscripcion.builder().id(1L).plan(PlanType.PRO).estado(EstadoSuscripcion.ACTIVA)
                .taller(Taller.builder().id(2L).activo(true).cierreEstado("ABIERTO").build()).build();
    }

    private static SubscriptionEmailCapture capture(JdbcTemplate jdbc, boolean enabled, boolean mail, String quarantine) {
        return new SubscriptionEmailCapture(jdbc, Clock.fixed(PREVIOUS, ZoneOffset.UTC),
                new SubscriptionEmailSettings(enabled, mail, quarantine), mock(ApplicationEventPublisher.class));
    }

    @Test
    void onlyEventsOfTheLastSevenDaysAreRecorded() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(any(String.class), any(Object[].class))).thenReturn(1);
        var capture = capture(jdbc, true, true, "false");
        Instant limit = PREVIOUS.minus(Duration.ofDays(7));
        capture.chargeRejected(subscription(), "old", BigDecimal.TEN, "ARS", limit.minusNanos(1), null);
        assertThat(mockingDetails(jdbc).getInvocations()).isEmpty();
        capture.chargeRejected(subscription(), "recent", BigDecimal.TEN, "ARS", limit, null);
        assertThat(mockingDetails(jdbc).getInvocations()).hasSize(1);
    }

    @Test
    void theFlagMailAndQuarantineEachTurnCaptureOff() {
        var jdbc = mock(JdbcTemplate.class);
        for (var capture : java.util.List.of(capture(jdbc, false, true, "false"), capture(jdbc, true, false, "false"),
                capture(jdbc, true, true, "true"))) {
            capture.chargeRejected(subscription(), "invoice", BigDecimal.TEN, "ARS", PREVIOUS, null);
            capture.renewalCancelled(subscription(), 1L, PAID_UNTIL);
        }
        verifyNoInteractions(jdbc);
    }
}
