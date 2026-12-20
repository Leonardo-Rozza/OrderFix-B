package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** {@code estadoDesde} moves only when the state really changes, or when the wait is restarted on purpose. */
class ReparacionEstadoDesdeTest {

    private static final LocalDateTime LONG_AGO = LocalDateTime.of(2026, 1, 5, 10, 0);

    private static Reparacion enEstado(EstadoReparacion estado) {
        Reparacion r = new Reparacion();
        r.setEstado(estado);
        r.setEstadoDesde(LONG_AGO);
        return r;
    }

    @Test
    void changingTheStateMovesIt() {
        Reparacion r = enEstado(EstadoReparacion.EN_PROCESO);

        r.setEstado(EstadoReparacion.COMPLETADO);

        assertThat(r.getEstadoDesde()).isAfter(LONG_AGO);
    }

    @Test
    void settingTheSameStateAgainDoesNotMoveIt() {
        Reparacion r = enEstado(EstadoReparacion.COMPLETADO);

        r.setEstado(EstadoReparacion.COMPLETADO);

        assertThat(r.getEstadoDesde()).isEqualTo(LONG_AGO);
    }

    @Test
    void goingBackToAStateAlreadyVisitedStartsItAgain() {
        Reparacion r = enEstado(EstadoReparacion.COMPLETADO);
        r.setEstado(EstadoReparacion.EN_PROCESO);
        r.setEstadoDesde(LONG_AGO);

        r.setEstado(EstadoReparacion.COMPLETADO);

        assertThat(r.getEstadoDesde()).isAfter(LONG_AGO);
    }

    @Test
    void aStateSetOnAFreshOrderStampsItWhenThereWasNone() {
        Reparacion r = new Reparacion();

        r.setEstado(EstadoReparacion.INGRESADO);

        assertThat(r.getEstadoDesde()).isNotNull();
    }

    @Test
    void restartingTheWaitMovesItWithoutChangingTheState() {
        Reparacion r = enEstado(EstadoReparacion.PRESUPUESTADO);

        r.reiniciarEspera();

        assertThat(r.getEstado()).isEqualTo(EstadoReparacion.PRESUPUESTADO);
        assertThat(r.getEstadoDesde()).isAfter(LONG_AGO);
    }

    @Test
    void anOrderBuiltByTheBuilderGetsItWhenPersisted() {
        Reparacion r = Reparacion.builder().build();
        assertThat(r.getEstadoDesde()).isNull();

        r.sellarEstadoDesdeAlCrear();

        assertThat(r.getEstadoDesde()).isNotNull();
    }
}
