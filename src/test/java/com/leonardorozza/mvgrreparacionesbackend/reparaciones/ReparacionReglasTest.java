package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.CobroRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.PresupuestoRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.RepuestoRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.ReparacionReglas.ReglasOrden;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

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

    private static Reparacion orden(long id, EstadoReparacion estado) {
        return Reparacion.builder().id(id).estado(estado).build();
    }

    @Test
    void unaListaGrandeUsaTresQueriesEnTotal() {
        when(tenant.currentTallerId()).thenReturn(7L);
        when(cobros.idsReparacionConCobros(anyList(), eq(7L))).thenReturn(List.of(2L));
        when(presupuestos.idsReparacionConPresupuestos(anyList(), eq(7L))).thenReturn(List.of(3L));
        when(repuestos.idsReparacionConRepuestos(anyList(), eq(7L))).thenReturn(List.of(4L));
        List<Reparacion> lista = List.of(
                orden(1, EstadoReparacion.INGRESADO), orden(2, EstadoReparacion.INGRESADO),
                orden(3, EstadoReparacion.INGRESADO), orden(4, EstadoReparacion.INGRESADO),
                orden(5, EstadoReparacion.ENTREGADO), orden(6, EstadoReparacion.EN_PROCESO));

        Map<Long, ReglasOrden> resultado = reglas.evaluar(lista);

        verify(cobros, times(1)).idsReparacionConCobros(any(), any());
        verify(presupuestos, times(1)).idsReparacionConPresupuestos(any(), any());
        verify(repuestos, times(1)).idsReparacionConRepuestos(any(), any());
        assertThat(lista).extracting(o -> resultado.get(o.getId()).eliminable())
                .containsExactly(true, false, false, false, false, false);
        assertThat(lista).extracting(o -> resultado.get(o.getId()).editable())
                .containsExactly(true, true, true, true, false, true);
        assertThat(resultado.get(5L).transicionesPermitidas()).isEmpty();
        assertThat(resultado.get(6L).transicionesPermitidas()).contains(EstadoReparacion.COMPLETADO);
    }

    @Test
    void sinOrdenesIngresadasNoConsultaElHistorial() {
        reglas.evaluar(List.of(orden(1, EstadoReparacion.EN_PROCESO), orden(2, EstadoReparacion.CANCELADO)));

        verifyNoInteractions(cobros, presupuestos, repuestos);
        verify(tenant, never()).currentTallerId();
    }
}
