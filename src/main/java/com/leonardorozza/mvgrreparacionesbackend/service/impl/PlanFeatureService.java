package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.PlanLimitException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanFeature;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Gating por entitlement: las funciones PRO requieren un trial o una suscripción PRO activa.
 * Hace cumplir la regla con 402 y expone el mismo resultado al frontend.
 */
@Service
@RequiredArgsConstructor
public class PlanFeatureService {

    /** Stable code of every 402 raised because a write needs PRO access. */
    public static final String CODIGO_FUNCION_PRO = "FUNCION_PRO";

    private final SuscripcionRepository suscripcionRepository;
    private final TenantService tenantService;
    private final SubscriptionEntitlementService entitlementService;

    /** Devuelve true si el taller tiene entitlement PRO, incluido el período de trial. */
    @Transactional(readOnly = true)
    public boolean esPro(Long tallerId) {
        return suscripcionRepository.findByTallerId(tallerId)
                .map(s -> entitlementService.resolve(s).tieneAccesoPro())
                .orElse(false);
    }

    /**
     * Lanza 402 {@code FUNCION_PRO} si la función pedida no está disponible en el plan del taller actual.
     * Solo se exige para ESCRIBIR: sin PRO el inventario y los cobros se pueden leer (solo lectura).
     */
    public void requerir(PlanFeature feature) {
        if (!esPro(tenantService.currentTallerId())) {
            throw new PlanLimitException(CODIGO_FUNCION_PRO, mensaje(feature));
        }
    }

    /** Mapa { funcion -> disponible } para que el frontend habilite/deshabilite la UI. */
    @Transactional(readOnly = true)
    public Map<String, Boolean> capacidades() {
        return capacidades(esPro(tenantService.currentTallerId()));
    }

    /** The one place that maps access to the capabilities map; {@code /api/suscripcion} uses it too. */
    public static Map<String, Boolean> capacidades(boolean accesoPro) {
        Map<String, Boolean> caps = new LinkedHashMap<>();
        for (PlanFeature f : PlanFeature.values()) {
            caps.put(f.getKey(), accesoPro);
        }
        return caps;
    }

    private String mensaje(PlanFeature feature) {
        String que = switch (feature) {
            case INVENTARIO -> "El inventario";
            case COBROS -> "La función de cobros manuales y resumen digital";
            case VENTAS -> "Vender en el mostrador";
            case SALIDAS -> "Registrar salidas";
            case ARQUEOS -> "Cerrar la caja";
            case EMPLEADOS_MULTIPLES -> "Agregar más empleados";
        };
        return que + " requiere una suscripción con acceso PRO vigente. Sin PRO podés ver tus datos, pero no modificarlos."
                + " Activá o reactivá PRO para habilitarla.";
    }
}
