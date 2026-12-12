package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.CobroRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.PresupuestoRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.RepuestoRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.reparacion.ReparacionResponseDTO;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReparacionReglasTest {

    private final CobroRepository cobros = mock(CobroRepository.class);
    private final PresupuestoRepository presupuestos = mock(PresupuestoRepository.class);
    private final RepuestoRepository repuestos = mock(RepuestoRepository.class);
    private final TenantService tenant = mock(TenantService.class);
    private final ReparacionReglas reglas = new ReparacionReglas(cobros, presupuestos, repuestos, tenant);

    private static ReparacionResponseDTO dto(long id, EstadoReparacion estado) {
        ReparacionResponseDTO dto = new ReparacionResponseDTO();
        dto.setId(id);
        dto.setEstado(estado);
        return dto;
    }

    @Test
    void unaListaGrandeUsaTresQueriesEnTotal() {
        when(tenant.currentTallerId()).thenReturn(7L);
        when(cobros.idsReparacionConCobros(anyList(), eq(7L))).thenReturn(List.of(2L));
        when(presupuestos.idsReparacionConPresupuestos(anyList(), eq(7L))).thenReturn(List.of(3L));
        when(repuestos.idsReparacionConRepuestos(anyList(), eq(7L))).thenReturn(List.of(4L));
        List<ReparacionResponseDTO> lista = List.of(
                dto(1, EstadoReparacion.INGRESADO), dto(2, EstadoReparacion.INGRESADO),
                dto(3, EstadoReparacion.INGRESADO), dto(4, EstadoReparacion.INGRESADO),
                dto(5, EstadoReparacion.ENTREGADO), dto(6, EstadoReparacion.EN_PROCESO));

        reglas.aplicar(lista);

        verify(cobros, times(1)).idsReparacionConCobros(any(), any());
        verify(presupuestos, times(1)).idsReparacionConPresupuestos(any(), any());
        verify(repuestos, times(1)).idsReparacionConRepuestos(any(), any());
        assertThat(lista).extracting(ReparacionResponseDTO::isEliminable)
                .containsExactly(true, false, false, false, false, false);
        assertThat(lista).extracting(ReparacionResponseDTO::isEditable)
                .containsExactly(true, true, true, true, false, true);
        assertThat(lista.get(4).getTransicionesPermitidas()).isEmpty();
        assertThat(lista.get(5).getTransicionesPermitidas()).contains(EstadoReparacion.COMPLETADO);
    }

    @Test
    void sinOrdenesIngresadasNoConsultaElHistorial() {
        reglas.aplicar(List.of(dto(1, EstadoReparacion.EN_PROCESO), dto(2, EstadoReparacion.CANCELADO)));

        verifyNoInteractions(cobros, presupuestos, repuestos);
        verify(tenant, never()).currentTallerId();
    }
}
