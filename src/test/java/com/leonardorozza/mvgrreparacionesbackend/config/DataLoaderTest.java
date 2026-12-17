package com.leonardorozza.mvgrreparacionesbackend.config;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.TallerRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DataLoaderTest {

    private final UserRepository users = mock(UserRepository.class);
    private final TallerRepository talleres = mock(TallerRepository.class);
    private final SuscripcionRepository suscripciones = mock(SuscripcionRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-12T15:00:00Z"), ZoneOffset.UTC);
    private final DataLoader loader = new DataLoader(users, talleres, suscripciones, encoder, new com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar(clock, "America/Argentina/Buenos_Aires", java.time.ZoneOffset.UTC));

    DataLoaderTest() {
        ReflectionTestUtils.setField(loader, "trialDias", 14);
        ReflectionTestUtils.setField(loader, "username", "admin");
        ReflectionTestUtils.setField(loader, "password", "secret");
        ReflectionTestUtils.setField(loader, "email", "admin@test.com");
        when(talleres.save(any(Taller.class))).thenAnswer(call -> call.getArgument(0));
        when(encoder.encode(any())).thenReturn("hash");
    }

    @Test
    void elTallerInicialRecibeLaMismaSuscripcionQueUnAutoregistro() {
        when(users.count()).thenReturn(0L);

        loader.run();

        ArgumentCaptor<Suscripcion> captor = ArgumentCaptor.forClass(Suscripcion.class);
        verify(suscripciones).save(captor.capture());
        Suscripcion s = captor.getValue();
        // PRO/ACTIVA sin período pagado cuenta como vencida y no deja crear reparaciones.
        assertThat(s.getPlan()).isEqualTo(PlanType.FREE);
        assertThat(s.getEstado()).isEqualTo(EstadoSuscripcion.TRIAL);
        assertThat(s.getFechaInicio()).isEqualTo(LocalDate.of(2026, 12, 12));
        assertThat(s.getFechaFinTrial()).isEqualTo(LocalDate.of(2026, 12, 26));
        assertThat(s.getTaller()).isNotNull();
    }

    @Test
    void laFechaDelTrialEsLaArgentinaAunqueEnUtcYaSeaElDiaSiguiente() {
        // 22:30 in Buenos Aires on 2026-12-12 is already 2026-12-13 in UTC.
        var noche = Clock.fixed(Instant.parse("2026-12-13T01:30:00Z"), ZoneOffset.UTC);
        var cargador = new DataLoader(users, talleres, suscripciones, encoder,
                new com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar(
                        noche, "America/Argentina/Buenos_Aires", ZoneOffset.UTC));
        ReflectionTestUtils.setField(cargador, "trialDias", 14);
        ReflectionTestUtils.setField(cargador, "username", "admin");
        ReflectionTestUtils.setField(cargador, "password", "secret");
        ReflectionTestUtils.setField(cargador, "email", "admin@test.com");
        when(users.count()).thenReturn(0L);

        cargador.run();

        ArgumentCaptor<Suscripcion> captor = ArgumentCaptor.forClass(Suscripcion.class);
        verify(suscripciones).save(captor.capture());
        assertThat(captor.getValue().getFechaInicio()).isEqualTo(LocalDate.of(2026, 12, 12));
        assertThat(captor.getValue().getFechaFinTrial()).isEqualTo(LocalDate.of(2026, 12, 26));
    }

    @Test
    void conUsuariosExistentesNoCreaNada() {
        when(users.count()).thenReturn(3L);

        loader.run();

        verify(talleres, never()).save(any());
        verify(suscripciones, never()).save(any());
    }
}
