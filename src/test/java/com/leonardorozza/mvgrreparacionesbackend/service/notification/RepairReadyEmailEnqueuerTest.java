package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Reparacion;
import com.leonardorozza.mvgrreparacionesbackend.clientes.persistence.Cliente;
import com.leonardorozza.mvgrreparacionesbackend.equipos.persistence.Equipo;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoReparacion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class RepairReadyEmailEnqueuerTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final Reparacion repair = mock(Reparacion.class);
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withBean(JdbcTemplate.class, () -> jdbc)
            .withBean(Clock.class, Clock::systemUTC)
            .withUserConfiguration(RepairReadyEmailEnqueuer.class);

    @Test void absentFlagIsDisabledWithoutReadingCustomerOrResolvingPersistence() {
        context.run(application -> {
            assertThat(application).hasSingleBean(RepairReadyEmailEnqueuer.class);
            // Spring initializes JdbcTemplate before the operation under observation.
            clearInvocations(jdbc);
            application.getBean(RepairReadyEmailEnqueuer.class).capture(repair, EstadoReparacion.EN_PROCESO);
            verifyNoInteractions(jdbc, repair);
        });
    }

    @Test void explicitFalseAndEnabledNoOpDoNotCapture() {
        new RepairReadyEmailEnqueuer(jdbc, Clock.systemUTC(), false).capture(repair, EstadoReparacion.EN_PROCESO);
        new RepairReadyEmailEnqueuer(jdbc, Clock.systemUTC(), true).capture(repair, EstadoReparacion.COMPLETADO);
        verifyNoInteractions(jdbc, repair);
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void mismatchedEquipmentOrCustomerWorkshopCannotCapture(boolean foreignEquipment) {
        Taller workshop = Taller.builder().id(1L).build();
        Taller foreign = Taller.builder().id(2L).build();
        Cliente customer = Cliente.builder().taller(foreignEquipment ? workshop : foreign).build();
        Equipo equipment = Equipo.builder().cliente(customer).taller(foreignEquipment ? foreign : workshop).build();
        Reparacion mismatched = Reparacion.builder().id(3L).taller(workshop).equipo(equipment)
                .estado(EstadoReparacion.COMPLETADO).build();

        assertThatThrownBy(() -> new RepairReadyEmailEnqueuer(jdbc, Clock.systemUTC(), true)
                .capture(mismatched, EstadoReparacion.EN_PROCESO))
                .isInstanceOf(IllegalStateException.class).hasMessage("Repair email event identity mismatch");
        verifyNoInteractions(jdbc);
    }

    @Test void enabledOtherStateDoesNotReadCustomerOrCapture() {
        when(repair.getEstado()).thenReturn(EstadoReparacion.LISTO_SIN_REPARAR);
        new RepairReadyEmailEnqueuer(jdbc, Clock.systemUTC(), true).capture(repair, EstadoReparacion.EN_PROCESO);
        verifyNoInteractions(jdbc);
        verify(repair).getEstado();
        verifyNoMoreInteractions(repair);
    }
}
