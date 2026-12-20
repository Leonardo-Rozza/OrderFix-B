package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.ArticuloRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.CobroRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.ReparacionAssembler;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** "Este mes" on the dashboard is the Argentine month, even on a UTC server on the last night of the month. */
@ExtendWith(MockitoExtension.class)
class DashboardServiceMesTests {

    private static final long TALLER_ID = 7L;

    @Mock private ReparacionRepository reparacionRepository;
    @Mock private SuscripcionRepository suscripcionRepository;
    @Mock private ArticuloRepository articuloRepository;
    @Mock private TenantService tenantService;
    @Mock private ReparacionAssembler assembler;
    @Mock private CobroRepository cobroRepository;
    @Mock private UserRepository userRepository;
    @Mock private SubscriptionEntitlementService entitlementService;
    @Mock private com.leonardorozza.mvgrreparacionesbackend.reparaciones.AvisoService avisoService;

    @Test
    void theMonthStartsAtArgentineMidnightOfTheFirst() {
        // 22:30 in Argentina on 30 Nov is 01:30 UTC on 1 Dec: still November for the workshop.
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T01:30:00Z"), ZoneOffset.UTC);
        BusinessCalendar calendar = new BusinessCalendar(clock, "America/Argentina/Buenos_Aires", ZoneOffset.UTC);
        DashboardService service = new DashboardService(reparacionRepository, suscripcionRepository,
                articuloRepository, tenantService, assembler, calendar, cobroRepository, userRepository,
                entitlementService, clock, avisoService);
        when(tenantService.currentTallerId()).thenReturn(TALLER_ID);
        Suscripcion suscripcion = Suscripcion.builder().build();
        when(suscripcionRepository.findByTallerId(TALLER_ID)).thenReturn(Optional.of(suscripcion));
        when(entitlementService.resolve(suscripcion)).thenReturn(new SubscriptionEntitlementPolicy.Entitlement(
                PlanType.FREE, EstadoSuscripcion.ACTIVA, null, false, false, true));
        when(reparacionRepository.countByTallerIdAndCreatedAtAfter(TALLER_ID, LocalDateTime.of(2026, 11, 1, 3, 0)))
                .thenReturn(4L);

        assertThat(service.obtener().reparacionesEsteMes()).isEqualTo(4L);
    }
}
