package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class ReparacionCierreTest {

    @ParameterizedTest
    @EnumSource(EstadoReparacion.class)
    void onlyClosedStatesStampTheClosingMoment(EstadoReparacion estado) {
        Reparacion r = new Reparacion();
        r.setEstado(estado);
        assertThat(r.getCerradaEn() != null).isEqualTo(estado.esCerrado());
    }

    @Test
    void theClosingMomentIsKeptOnceSet() {
        Reparacion r = new Reparacion();
        LocalDateTime first = LocalDateTime.now().minusDays(3);
        r.setCerradaEn(first);
        r.setEstado(EstadoReparacion.ENTREGADO);
        assertThat(r.getCerradaEn()).isEqualTo(first);
    }

    @Test
    void theLinkExpiresThirtyDaysAfterClosingNotBefore() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 18, 12, 0);
        Reparacion r = new Reparacion();
        r.setEstado(EstadoReparacion.CANCELADO);
        r.setCerradaEn(now.minusDays(30).plusMinutes(1));
        assertThat(r.linkPublicoVencido(now)).isFalse();
        r.setCerradaEn(now.minusDays(30).minusMinutes(1));
        assertThat(r.linkPublicoVencido(now)).isTrue();
    }

    @Test
    void anOpenRepairNeverExpires() {
        Reparacion r = new Reparacion();
        r.setEstado(EstadoReparacion.EN_PROCESO);
        r.setCerradaEn(LocalDateTime.now().minusYears(1));
        assertThat(r.linkPublicoVencido(LocalDateTime.now())).isFalse();
    }
}
