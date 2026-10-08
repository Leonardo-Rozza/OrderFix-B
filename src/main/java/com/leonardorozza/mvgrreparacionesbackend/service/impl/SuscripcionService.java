package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanFeature;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.OfertaProResponseDto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.SuscripcionResponseDto;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.YearMonth;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SuscripcionService {

    private final SuscripcionRepository suscripcionRepository;
    private final TenantService tenantService;
    private final SubscriptionEntitlementService entitlementService;
    private final Clock clock;
    private final MercadoPagoProperties mercadoPagoProperties;

    @Value("${plan.free.max-reparaciones-mes:25}")
    private int freeMaxReparacionesMes;

    @Transactional(readOnly = true)
    public SuscripcionResponseDto miSuscripcion() {
        Long tallerId = tenantService.currentTallerId();

        Suscripcion suscripcion = suscripcionRepository.findByTallerId(tallerId)
                .orElseThrow(() -> new ResourceNotFoundException("El taller no tiene una suscripción asociada."));

        // Consumo del mes desde el contador (0 si cambió el mes y todavía no se cargó nada)
        String mesActual = YearMonth.now(clock).toString();
        long usadasEsteMes = mesActual.equals(suscripcion.getConsumoMes()) ? suscripcion.getReparacionesMes() : 0;

        var entitlement = entitlementService.resolve(suscripcion);
        Integer limite = entitlement.tieneAccesoPro() ? null : freeMaxReparacionesMes;

        return new SuscripcionResponseDto(
                entitlement.plan(),
                entitlement.estado(),
                suscripcion.getFechaInicio(),
                suscripcion.getFechaFinTrial(),
                suscripcion.getProximoCobro(),
                usadasEsteMes,
                limite,
                capabilities(entitlement.tieneAccesoPro()),
                ofertaPro(),
                entitlement.accesoProHasta(),
                entitlement.renovacionCancelada()
        );
    }

    private Map<String, Boolean> capabilities(boolean hasProAccess) {
        Map<String, Boolean> capabilities = new LinkedHashMap<>();
        for (PlanFeature feature : PlanFeature.values()) {
            capabilities.put(feature.getKey(), hasProAccess);
        }
        return capabilities;
    }

    private OfertaProResponseDto ofertaPro() {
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
        return new OfertaProResponseDto(precio, moneda,
                mercadoPagoProperties.isEnabled() && mercadoPagoProperties.isCheckoutEnabled());
    }
}
