package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class SuscripcionServiceTest {
    private static final long TALLER_ID = 42L;
    private static final Map<String, Boolean> FUNCIONES = Map.of(
            "inventario", true, "cobros", true, "empleadosMultiples", true, "ventas", true, "salidas", true, "arqueos", true);
    private final SuscripcionRepository suscripciones = mock(SuscripcionRepository.class);
    private final TenantService tenant = mock(TenantService.class);
    private final SubscriptionEntitlementService funciones = mock(SubscriptionEntitlementService.class);
    private final com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionProviderLinkRepository links =
            mock(com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionProviderLinkRepository.class);
    private final com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionPaymentRepository payments =
            mock(com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionPaymentRepository.class);
    private final MercadoPagoProperties mercadoPago = new MercadoPagoProperties();
    private final SubscriptionRenewalNoticeService notices = mock(SubscriptionRenewalNoticeService.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-09-12T12:00:00Z"),
            ZoneId.of("America/Argentina/Buenos_Aires"));
    private final SuscripcionService servicio = new SuscripcionService(
            suscripciones, tenant, funciones, new com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar(clock, "America/Argentina/Buenos_Aires", java.time.ZoneOffset.UTC), mercadoPago, notices,
            new ProPricingService(mercadoPago, links, payments, mock(com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureEffects.class), clock));
    private Suscripcion suscripcion;

    @BeforeEach
    void prepararSuscripcionDelTaller() {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("owner", null, AuthorityUtils.createAuthorityList("ROLE_ADMIN")));
        suscripcion = Suscripcion.builder()
                .plan(PlanType.FREE)
                .estado(EstadoSuscripcion.ACTIVA)
                .fechaInicio(LocalDate.of(2026, 8, 1))
                .fechaFinTrial(LocalDate.of(2026, 8, 15))
                .consumoMes("2026-09")
                .reparacionesMes(9)
                .build();
        when(tenant.currentTallerId()).thenReturn(TALLER_ID);
        when(suscripciones.findByTallerId(TALLER_ID)).thenReturn(Optional.of(suscripcion));
        when(funciones.resolve(suscripcion)).thenAnswer(invocation -> {
            boolean pro = suscripcion.getEstado() == EstadoSuscripcion.TRIAL
                    || (suscripcion.getPlan() == PlanType.PRO && suscripcion.getEstado() == EstadoSuscripcion.ACTIVA);
            return new SubscriptionEntitlementPolicy.Entitlement(suscripcion.getPlan(), suscripcion.getEstado(),
                    null, false, pro, true);
        });
        when(notices.resolve(org.mockito.ArgumentMatchers.eq(suscripcion), org.mockito.ArgumentMatchers.any()))
                .thenReturn(SubscriptionEntitlementPolicy.RenewalNotice.NONE);
        ReflectionTestUtils.setField(servicio, "freeMaxReparacionesMes", 25);
    }

    @AfterEach void clearOwner() { SecurityContextHolder.clearContext(); }

    @ParameterizedTest
    @CsvSource({"false, false, false", "false, true, false", "true, false, false", "true, true, true"})
    void ofertaUsaPrecioConfiguradoYRequiereAmbasHabilitaciones(boolean integrada, boolean altas, boolean disponible) {
        mercadoPago.setEnabled(integrada);
        mercadoPago.setCheckoutEnabled(altas);
        mercadoPago.setAmount(new BigDecimal("32145.67"));
        mercadoPago.setCurrency(" ars ");

        var respuesta = servicio.miSuscripcion();

        assertThat(respuesta.ofertaPro()).isNotNull();
        assertThat(respuesta.ofertaPro().precioMensual()).isEqualByComparingTo("32145.67");
        assertThat(respuesta.ofertaPro().moneda()).isEqualTo("ARS");
        assertThat(respuesta.ofertaPro().contratacionDisponible()).isEqualTo(disponible);
        // La lectura no normaliza ni modifica la configuración del proveedor.
        assertThat(mercadoPago.getCurrency()).isEqualTo(" ars ");
        verificarLecturaDelTaller();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "-0.01"})
    void importeAusenteOCeroONegativoOmiteOfertaSinRomperElPlan(String importe) {
        mercadoPago.setAmount(importe == null ? null : new BigDecimal(importe));

        var respuesta = servicio.miSuscripcion();

        assertThat(respuesta.ofertaPro()).isNull();
        assertThat(respuesta.plan()).isEqualTo(PlanType.FREE);
        assertThat(respuesta.reparacionesEsteMes()).isEqualTo(9);
        assertThat(respuesta.funciones().values()).containsOnly(false);
        verificarLecturaDelTaller();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "AR", "ARS1", "AR S", "$AR"})
    void monedaInvalidaOmiteOfertaConMercadoPagoApagado(String moneda) {
        mercadoPago.setCurrency(moneda);

        var respuesta = servicio.miSuscripcion();

        assertThat(respuesta.ofertaPro()).isNull();
        assertThat(respuesta.limiteReparacionesMes()).isEqualTo(25);
        verificarLecturaDelTaller();
    }

    @Test
    void trialConservaFuncionesYConsumoAunqueLaContratacionEsteApagada() {
        suscripcion.setEstado(EstadoSuscripcion.TRIAL);
        suscripcion.setFechaFinTrial(LocalDate.of(2026, 9, 25));

        var respuesta = servicio.miSuscripcion();

        assertThat(respuesta.plan()).isEqualTo(PlanType.FREE);
        assertThat(respuesta.estado()).isEqualTo(EstadoSuscripcion.TRIAL);
        assertThat(respuesta.fechaInicio()).isEqualTo(suscripcion.getFechaInicio());
        assertThat(respuesta.fechaFinTrial()).isEqualTo(suscripcion.getFechaFinTrial());
        assertThat(respuesta.reparacionesEsteMes()).isEqualTo(9);
        assertThat(respuesta.limiteReparacionesMes()).isNull();
        assertThat(respuesta.funciones()).isEqualTo(FUNCIONES);
        assertThat(respuesta.ofertaPro().contratacionDisponible()).isFalse();
        verificarLecturaDelTaller();
    }

    @Test
    void courtesyEndDateIsExposedAndTheMotivoNeverIs() {
        var until = LocalDate.of(2026, 12, 31);
        suscripcion.setCortesiaProMotivo("beta tester");
        when(funciones.resolve(suscripcion)).thenReturn(new SubscriptionEntitlementPolicy.Entitlement(
                PlanType.PRO, EstadoSuscripcion.ACTIVA, null, false, true, true, until));

        var respuesta = servicio.miSuscripcion();

        assertThat(respuesta.cortesiaProHasta()).isEqualTo(until);
        assertThat(respuesta.limiteReparacionesMes()).isNull();
        assertThat(respuesta.soloLectura()).isFalse();
        assertThat(java.util.Arrays.stream(respuesta.getClass().getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName)).noneMatch(name -> name.toLowerCase().contains("motivo"));
    }

    @Test
    void ofertaOperativaNoCambiaPlanProActivoNiElReinicioDeConsumoMensual() {
        mercadoPago.setEnabled(true);
        mercadoPago.setCheckoutEnabled(true);
        suscripcion.setPlan(PlanType.PRO);
        suscripcion.setConsumoMes("2026-08");
        suscripcion.setProximoCobro(LocalDate.of(2026, 9, 20));

        var respuesta = servicio.miSuscripcion();

        assertThat(respuesta.plan()).isEqualTo(PlanType.PRO);
        assertThat(respuesta.estado()).isEqualTo(EstadoSuscripcion.ACTIVA);
        assertThat(respuesta.proximoCobro()).isEqualTo(suscripcion.getProximoCobro());
        assertThat(respuesta.reparacionesEsteMes()).isZero();
        assertThat(respuesta.limiteReparacionesMes()).isNull();
        // Indica oferta operativa, no autorización para crear una segunda suscripción.
        assertThat(respuesta.ofertaPro().contratacionDisponible()).isTrue();
        assertThat(suscripcion.getReparacionesMes()).isEqualTo(9);
        assertThat(suscripcion.getConsumoMes()).isEqualTo("2026-08");
        verificarLecturaDelTaller();
    }

    private void verificarLecturaDelTaller() {
        verify(suscripciones).findByTallerId(TALLER_ID);
        verifyNoMoreInteractions(suscripciones);
    }

    @Test
    void trialDaysLeftCountFromTheArgentineToday() {
        // 2026-09-12 12:00 UTC is 2026-09-12 09:00 in Buenos Aires.
        suscripcion.setEstado(EstadoSuscripcion.TRIAL);
        suscripcion.setFechaFinTrial(LocalDate.of(2026, 9, 12));
        assertThat(servicio.miSuscripcion().diasRestantesPrueba()).isZero();
        suscripcion.setFechaFinTrial(LocalDate.of(2026, 9, 13));
        assertThat(servicio.miSuscripcion().diasRestantesPrueba()).isEqualTo(1);
        assertThat(servicio.miSuscripcion().soloLectura()).isFalse();
    }

    @Test
    void outsideTheTrialThereAreNoDaysLeftAndFreeIsReadOnly() {
        var respuesta = servicio.miSuscripcion();
        assertThat(respuesta.diasRestantesPrueba()).isNull();
        assertThat(respuesta.soloLectura()).isTrue();
    }

    @Test
    void theChargeDateIsTheArgentineDayOfTheInstantMercadoPagoReported() {
        // 2026-10-01 01:00 UTC is still 2026-09-30 in Buenos Aires.
        suscripcion.setMpNextPaymentAt(Instant.parse("2026-10-01T01:00:00Z"));
        suscripcion.setProximoCobro(LocalDate.of(2026, 10, 1));
        assertThat(servicio.miSuscripcion().proximoCobro()).isEqualTo(LocalDate.of(2026, 9, 30));
    }
}
