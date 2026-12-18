package com.leonardorozza.mvgrreparacionesbackend.service.dto.presupuesto;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoPresupuesto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoPresupuesto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Budget as the customer sees it on the public tracking page: only what the page shows. {@code id} is
 * the identity the answer POST must echo; no repair id, no audit timestamps.
 */
public record PresupuestoPublicoDTO(
        Long id,
        EstadoPresupuesto estado,
        TipoPresupuesto tipo,
        List<ItemPresupuestoDTO> items,
        BigDecimal total,
        BigDecimal manoDeObraTotal,
        BigDecimal repuestosTotal,
        Integer validezDias,
        LocalDateTime validoHasta,
        boolean vencido,
        String observaciones,
        LocalDateTime fechaRespuesta
) {
    public static PresupuestoPublicoDTO de(PresupuestoResponseDTO p) {
        return new PresupuestoPublicoDTO(p.id(), p.estado(), p.tipo(), p.items(), p.total(), p.manoDeObraTotal(),
                p.repuestosTotal(), p.validezDias(), p.validoHasta(), p.vencido(), p.observaciones(),
                p.fechaRespuesta());
    }
}
