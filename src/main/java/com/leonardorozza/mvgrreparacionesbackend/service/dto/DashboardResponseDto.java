package com.leonardorozza.mvgrreparacionesbackend.service.dto;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.ReparacionResponse;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Métricas del taller actual para la pantalla de inicio/dashboard.
 */
public record DashboardResponseDto(
        Map<EstadoReparacion, Long> reparacionesPorEstado, // los 12 estados, 0 si no hay
        long totalReparaciones,
        long reparacionesEsteMes,
        long equiposListos,            // COMPLETADO + LISTO_SIN_REPARAR (esperando retiro)
        long articulosStockBajo,       // artículos con stock <= mínimo
        PlanType plan,                 // del entitlement efectivo
        EstadoSuscripcion estadoSuscripcion,
        Integer limiteReparacionesMes, // null = ilimitado (PRO o prueba con acceso PRO)
        long cupoUsadoMes,             // el mismo "usadas este mes" que /api/suscripcion
        List<ReparacionResponse> ultimasReparaciones,
        Dinero dinero,                 // null para USER: la plata del taller es solo del ADMIN
        Taller taller,
        List<Tecnico> tecnicos
) {

    public record Dinero(
            BigDecimal cobradoHoy,
            BigDecimal cobradoMes,
            BigDecimal pendienteDeCobro,   // saldo de órdenes terminadas (listas o entregadas)
            long ordenesConSaldo,
            BigDecimal ticketPromedioMes,  // promedio del total de las entregadas del mes; null si no hay
            long entregadasMes
    ) {
    }

    public record Taller(
            long activas,
            long atrasadas,
            long listosParaRetirar,
            long listosDemorados,
            int diasDemora,
            long presupuestosEsperando,
            BigDecimal tiempoPromedioDias, // ingreso a entrega, entregadas de los últimos 90 días; null si no hay
            long avisosPendientes          // clientes por avisar: el total de GET /api/reparaciones/avisos-pendientes
    ) {
    }

    public record Tecnico(
            Long tecnicoId,                // null = "Sin asignar"
            String nombre,
            long activas,
            long terminadasMes
    ) {
    }
}
