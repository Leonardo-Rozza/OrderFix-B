package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.PlanLimitException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.YearMonth;

/**
 * Hace cumplir los límites del plan del taller (freemium).
 * FREE+ACTIVA: tope mensual de reparaciones. TRIAL y PRO+ACTIVA: ilimitado.
 * Suscripción VENCIDA/CANCELADA: bloquea la escritura.
 *
 * El consumo se lleva con un contador mensual en la suscripción ({@code consumoMes}/{@code reparacionesMes})
 * que NO baja al borrar reparaciones (no se puede esquivar el límite) y se reinicia al cambiar de mes (del negocio, en hora argentina).
 */
@Service
@RequiredArgsConstructor
public class PlanLimitService {

    private final SuscripcionRepository suscripcionRepository;
    private final SubscriptionEntitlementService entitlementService;
    private final BusinessCalendar calendar;

    @Value("${plan.free.max-reparaciones-mes:25}")
    private int freeMaxReparacionesMes;

    /**
     * Valida que el taller pueda crear una reparación y registra el uso (incrementa el contador del mes).
     * Debe llamarse dentro de la transacción de creación: si la creación falla, el contador se revierte.
     */
    @Transactional
    public void registrarUsoReparacion(Long tallerId) {
        Suscripcion suscripcion = suscripcionRepository.findByTallerId(tallerId)
                .orElseThrow(() -> new PlanLimitException(
                        "PLAN_SIN_SUSCRIPCION", "El taller no tiene una suscripción asociada."));

        var entitlement = entitlementService.resolve(suscripcion);
        if (!entitlement.permiteReparaciones()) {
            throw new PlanLimitException(
                    "SUSCRIPCION_NO_VIGENTE",
                    "Tu suscripción no está vigente. Reactivá tu plan para seguir cargando reparaciones.");
        }

        // Reinicio del contador al cambiar de mes
        String mesActual = YearMonth.from(calendar.hoy()).toString(); // "2026-06", Argentine month
        if (!mesActual.equals(suscripcion.getConsumoMes())) {
            suscripcion.setConsumoMes(mesActual);
            suscripcion.setReparacionesMes(0);
        }

        // Solo FREE activo tiene tope: TRIAL y PRO+ACTIVA cuentan con entitlement PRO.
        if (!entitlement.tieneAccesoPro()
                && suscripcion.getReparacionesMes() >= freeMaxReparacionesMes) {
            throw new PlanLimitException(
                    "LIMITE_PLAN_ALCANZADO",
                    "Alcanzaste el límite de " + freeMaxReparacionesMes
                            + " reparaciones del mes del plan FREE. Pasá a PRO para tener reparaciones ilimitadas.");
        }

        suscripcion.setReparacionesMes(suscripcion.getReparacionesMes() + 1);
        suscripcionRepository.save(suscripcion);
    }
}
