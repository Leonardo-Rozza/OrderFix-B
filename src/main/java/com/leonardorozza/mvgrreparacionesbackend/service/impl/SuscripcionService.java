package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.config.security.RolActual;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.OfertaProResponseDto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.SuscripcionResponseDto;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class SuscripcionService {

    private final SuscripcionRepository suscripcionRepository;
    private final TenantService tenantService;
    private final SubscriptionEntitlementService entitlementService;
    private final BusinessCalendar calendar;
    private final MercadoPagoProperties mercadoPagoProperties;
    private final SubscriptionRenewalNoticeService renewalNotices;
    private final ProPricingService pricing;

    @Value("${plan.free.max-reparaciones-mes:25}")
    private int freeMaxReparacionesMes;

    /** Every member needs the features to use the app; only the owner reads the billing. */
    @Transactional(readOnly = true)
    public SuscripcionResponseDto miSuscripcion() {
        Long tallerId = tenantService.currentTallerId();

        Suscripcion suscripcion = suscripcionRepository.findByTallerId(tallerId)
                .orElseThrow(() -> new ResourceNotFoundException("El taller no tiene una suscripción asociada."));

        // Consumo del mes desde el contador (0 si cambió el mes y todavía no se cargó nada)
        LocalDate hoy = calendar.hoy();
        String mesActual = YearMonth.from(hoy).toString();
        long usadasEsteMes = mesActual.equals(suscripcion.getConsumoMes()) ? suscripcion.getReparacionesMes() : 0;

        var entitlement = entitlementService.resolve(suscripcion);
        Integer limite = entitlement.tieneAccesoPro() ? null : freeMaxReparacionesMes;
        Integer diasRestantesPrueba = entitlement.estado() == EstadoSuscripcion.TRIAL
                && suscripcion.getFechaFinTrial() != null
                ? (int) ChronoUnit.DAYS.between(hoy, suscripcion.getFechaFinTrial()) : null;
        var renewal = renewalNotices.resolve(suscripcion, entitlement);

        var respuesta = new SuscripcionResponseDto(
                entitlement.plan(),
                entitlement.estado(),
                suscripcion.getFechaInicio(),
                suscripcion.getFechaFinTrial(),
                proximoCobro(suscripcion),
                usadasEsteMes,
                limite,
                PlanFeatureService.capacidades(entitlement.tieneAccesoPro()),
                ofertaPro(suscripcion),
                entitlement.accesoProHasta(),
                entitlement.renovacionCancelada(),
                diasRestantesPrueba,
                !entitlement.tieneAccesoPro(),
                entitlement.cortesiaProHasta(),
                renewal.cobroRechazado(),
                renewal.margenHasta(),
                pricing.renewal(suscripcion)
        );
        return RolActual.esAdmin() ? respuesta : respuesta.sinFacturacion();
    }

    /** The charge date as the workshop lives it (Argentine calendar), derived from the instant MP reported. */
    private LocalDate proximoCobro(Suscripcion suscripcion) {
        return suscripcion.getMpNextPaymentAt() != null
                ? suscripcion.getMpNextPaymentAt().atZone(calendar.zone()).toLocalDate()
                : suscripcion.getProximoCobro();
    }

    private OfertaProResponseDto ofertaPro(Suscripcion suscripcion) {
        // La configuración de MP apagado puede estar incompleta. No debe impedir
        // consultar el plan ni presentar una oferta que no se puede interpretar.
        BigDecimal precio = mercadoPagoProperties.getAmount();
        String moneda = mercadoPagoProperties.getCurrency();
        if (precio == null || precio.signum() <= 0 || moneda == null) {
            return null;
        }
        moneda = moneda.trim().toUpperCase(Locale.ROOT);
        if (!moneda.matches("[A-Z]{3}")) {
            return null;
        }
        var oferta = pricing.offer(suscripcion);
        boolean promocion = oferta.price().promotional();
        return new OfertaProResponseDto(oferta.price().amount(), moneda,
                mercadoPagoProperties.isEnabled() && mercadoPagoProperties.isCheckoutEnabled(),
                promocion ? oferta.price().regularAmount() : null, promocion ? oferta.promoMonthsLeft() : null);
    }
}
