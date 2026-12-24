package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.CobroRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.TallerQrCobroRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.TallerRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.finanzas.CobroInvariantPolicy;
import com.leonardorozza.mvgrreparacionesbackend.salidas.SalidaService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The cash summary covers the Argentine business day even when the server clock runs in UTC. */
@ExtendWith(MockitoExtension.class)
class CobroServiceCajaTests {

    private static final long TALLER_ID = 31L;

    @Mock private CobroRepository cobroRepository;
    @Mock private ReparacionRepository reparacionRepository;
    @Mock private TallerQrCobroRepository tallerQrCobroRepository;
    @Mock private UserRepository userRepository;
    @Mock private TenantService tenantService;
    @Mock private PlanFeatureService planFeatureService;
    @Mock private CobroInvariantPolicy cobroInvariantPolicy;
    @Mock private TallerRepository tallerRepository;
    @Mock private SalidaService salidaService;

    @BeforeEach
    void actAsAdmin() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "admin", "n/a", List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    /** 22:30 in Argentina on 14 Dec is 01:30 UTC on 15 Dec; timestamps are stored in UTC. */
    private CobroService serviceOnAUtcServerAtNight() {
        BusinessCalendar calendar = new BusinessCalendar(
                Clock.fixed(Instant.parse("2026-12-15T01:30:00Z"), ZoneOffset.UTC),
                "America/Argentina/Buenos_Aires", ZoneOffset.UTC);
        return new CobroService(cobroRepository, reparacionRepository, tallerQrCobroRepository, userRepository,
                tenantService, planFeatureService, cobroInvariantPolicy, calendar, tallerRepository, salidaService);
    }

    @Test
    void todaysCashIsTheArgentineDayNotTheUtcOne() {
        when(tenantService.currentTallerId()).thenReturn(TALLER_ID);
        when(cobroRepository.findByTallerIdAndAnuladoAtIsNullAndCreatedAtBetween(
                TALLER_ID, LocalDateTime.of(2026, 12, 14, 3, 0), LocalDateTime.of(2026, 12, 15, 3, 0)))
                .thenReturn(List.of());

        var caja = serviceOnAUtcServerAtNight().caja(null, null);

        assertThat(caja.desde()).isEqualTo(LocalDate.of(2026, 12, 14));
        assertThat(caja.hasta()).isEqualTo(LocalDate.of(2026, 12, 14));
        verify(cobroRepository).findByTallerIdAndAnuladoAtIsNullAndCreatedAtBetween(
                TALLER_ID, LocalDateTime.of(2026, 12, 14, 3, 0), LocalDateTime.of(2026, 12, 15, 3, 0));
    }

    @Test
    void anExplicitRangeAlsoUsesArgentineDayBoundaries() {
        when(tenantService.currentTallerId()).thenReturn(TALLER_ID);
        when(cobroRepository.findByTallerIdAndAnuladoAtIsNullAndCreatedAtBetween(
                TALLER_ID, LocalDateTime.of(2026, 12, 1, 3, 0), LocalDateTime.of(2026, 12, 8, 3, 0)))
                .thenReturn(List.of());

        serviceOnAUtcServerAtNight().caja(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7));

        verify(cobroRepository).findByTallerIdAndAnuladoAtIsNullAndCreatedAtBetween(
                TALLER_ID, LocalDateTime.of(2026, 12, 1, 3, 0), LocalDateTime.of(2026, 12, 8, 3, 0));
    }
}
