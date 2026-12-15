package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.ReparacionAssembler;

import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoPago;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.ArticuloRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.DashboardResponseDto;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.ReparacionResponse;
import com.leonardorozza.mvgrreparacionesbackend.service.finanzas.EstadoCuentaOrden;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class DashboardService {

    private final ReparacionRepository reparacionRepository;
    private final SuscripcionRepository suscripcionRepository;
    private final ArticuloRepository articuloRepository;
    private final TenantService tenantService;
    private final ReparacionAssembler assembler;
    private final BusinessCalendar businessCalendar;

    @Value("${plan.free.max-reparaciones-mes:25}")
    private int freeMaxReparacionesMes;

    @Transactional(readOnly = true)
    public DashboardResponseDto obtener() {
        Long tallerId = tenantService.currentTallerId();

        Map<EstadoReparacion, Long> porEstado = new LinkedHashMap<>();
        for (EstadoReparacion estado : EstadoReparacion.values()) {
            porEstado.put(estado, reparacionRepository.countByTallerIdAndEstado(tallerId, estado));
        }

        long total = reparacionRepository.countByTallerId(tallerId);

        // Mes del negocio (Argentina), no del reloj del servidor.
        LocalDateTime inicioMes = businessCalendar.inicioDelDia(businessCalendar.hoy().withDayOfMonth(1));
        long esteMes = reparacionRepository.countByTallerIdAndCreatedAtAfter(tallerId, inicioMes);

        long listos = porEstado.getOrDefault(EstadoReparacion.COMPLETADO, 0L);
        long articulosStockBajo = articuloRepository.countStockBajo(tallerId);

        Suscripcion suscripcion = suscripcionRepository.findByTallerId(tallerId)
                .orElseThrow(() -> new ResourceNotFoundException("El taller no tiene una suscripción asociada."));

        Integer limite = (suscripcion.getPlan() == PlanType.PRO) ? null : freeMaxReparacionesMes;

        var ultimas = assembler.responder(reparacionRepository.findTop5ByTallerIdOrderByIdDesc(tallerId));

        return new DashboardResponseDto(
                porEstado,
                total,
                esteMes,
                listos,
                articulosStockBajo,
                suscripcion.getPlan(),
                suscripcion.getEstado(),
                limite,
                ultimas
        );
    }
}
