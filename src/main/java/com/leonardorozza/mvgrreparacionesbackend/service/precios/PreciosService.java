package com.leonardorozza.mvgrreparacionesbackend.service.precios;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.CotizacionDolar;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.CotizacionDolarRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.TallerRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.precios.PreciosConfigRequestDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.precios.PreciosConfigResponseDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** Dollar rate in use and markup of the workshop. The one place that decides which rate wins. */
@Service
@RequiredArgsConstructor
public class PreciosService {

    /** A published rate older than this many days is flagged as outdated. */
    static final int DIAS_DESACTUALIZADO = 7;

    private final TallerRepository tallerRepository;
    private final CotizacionDolarRepository cotizacionRepository;
    private final TenantService tenantService;
    private final BusinessCalendar calendar;

    /** The rate and markup for the current workshop, read once per request. */
    @Transactional(readOnly = true)
    public PreciosContexto contexto() {
        return contexto(tenantService.currentTallerId());
    }

    @Transactional(readOnly = true)
    public PreciosContexto contexto(Long tallerId) {
        var ajustes = tallerRepository.findAjustesPreciosById(tallerId).orElse(null);
        BigDecimal propio = ajustes == null ? null : ajustes.getDolarPropio();
        BigDecimal tasa = propio != null ? propio
                : cotizacionRepository.findFirstByOrderByFechaDesc().map(CotizacionDolar::getValor).orElse(null);
        return new PreciosContexto(tasa, ajustes == null ? null : ajustes.getRecargo());
    }

    @Transactional(readOnly = true)
    public PreciosConfigResponseDTO obtener() {
        return armar(tenantService.currentTallerId());
    }

    @Transactional
    public PreciosConfigResponseDTO actualizar(PreciosConfigRequestDTO request) {
        Long tallerId = tenantService.currentTallerId();
        Taller taller = tallerRepository.findByIdForUpdate(tallerId)
                .orElseThrow(() -> new ResourceNotFoundException("Taller no encontrado."));
        BigDecimal propio = request.dolarPropio();
        boolean mismoValor = propio != null && taller.getDolarPropio() != null
                && taller.getDolarPropio().compareTo(propio) == 0;
        if (propio == null) {
            taller.setDolarPropio(null);
            taller.setDolarPropioFecha(null);
        } else if (!mismoValor) {
            taller.setDolarPropio(propio);
            taller.setDolarPropioFecha(calendar.hoy()); // the day it was set; a resend of the same value keeps it
        }
        taller.setRecargo(request.recargo());
        tallerRepository.save(taller);
        return armar(tallerId);
    }

    private PreciosConfigResponseDTO armar(Long tallerId) {
        var ajustes = tallerRepository.findAjustesPreciosById(tallerId).orElse(null);
        CotizacionDolar oficial = cotizacionRepository.findFirstByOrderByFechaDesc().orElse(null);
        BigDecimal propio = ajustes == null ? null : ajustes.getDolarPropio();

        PreciosConfigResponseDTO.Dolar enUso = null;
        if (propio != null) {
            enUso = new PreciosConfigResponseDTO.Dolar(propio, "PROPIO", ajustes.getDolarPropioFecha(), false);
        } else if (oficial != null) {
            LocalDate hoy = calendar.hoy();
            boolean viejo = ChronoUnit.DAYS.between(oficial.getFecha(), hoy) > DIAS_DESACTUALIZADO;
            enUso = new PreciosConfigResponseDTO.Dolar(oficial.getValor(), "OFICIAL", oficial.getFecha(), viejo);
        }
        return new PreciosConfigResponseDTO(
                enUso,
                oficial == null ? null : new PreciosConfigResponseDTO.DolarOficial(oficial.getValor(), oficial.getFecha()),
                propio,
                ajustes == null ? null : ajustes.getRecargo());
    }
}
