package com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.TransicionesEstado;

import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransicionesEstadoTest {

    @Test
    void elRetrabajoVuelveDeCompletadoAEnProceso() {
        assertThat(TransicionesEstado.permitida(COMPLETADO, EN_PROCESO)).isTrue();
    }

    @Test
    void elClienteRetiraSinTerminarDesdeEnProceso() {
        assertThat(TransicionesEstado.permitida(EN_PROCESO, LISTO_SIN_REPARAR)).isTrue();
    }

    @Test
    void entregarSoloDesdeCompletadoOListoSinReparar() {
        for (EstadoReparacion desde : EstadoReparacion.values()) {
            boolean esperado = desde == COMPLETADO || desde == LISTO_SIN_REPARAR || desde == ENTREGADO;
            assertThat(TransicionesEstado.permitida(desde, ENTREGADO)).as(desde.name()).isEqualTo(esperado);
        }
    }

    @ParameterizedTest
    @EnumSource(value = EstadoReparacion.class, names = {"ENTREGADO", "CANCELADO", "ABANDONADO"})
    void losCerradosNoTienenSalida(EstadoReparacion cerrado) {
        assertThat(cerrado.esCerrado()).isTrue();
        assertThat(TransicionesEstado.destinos(cerrado)).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = EstadoReparacion.class, mode = EnumSource.Mode.EXCLUDE,
            names = {"ENTREGADO", "CANCELADO", "ABANDONADO"})
    void losAbiertosTienenAlMenosUnDestino(EstadoReparacion abierto) {
        assertThat(abierto.esCerrado()).isFalse();
        assertThat(TransicionesEstado.destinos(abierto)).isNotEmpty().doesNotContain(abierto);
    }

    @Test
    void losDestinosSalenEnElOrdenDelEnum() {
        assertThat(TransicionesEstado.destinos(EN_PROCESO)).containsExactly(
                ESPERANDO_REPUESTO, ESPERANDO_ADICIONAL, NO_REPARABLE, COMPLETADO, LISTO_SIN_REPARAR);
        assertThat(TransicionesEstado.destinos(COMPLETADO)).containsExactly(EN_PROCESO, ENTREGADO, ABANDONADO);
    }

    @Test
    void elErrorTieneCodigoYUsaLasEtiquetasEnEspanol() {
        assertThatThrownBy(() -> TransicionesEstado.validar(INGRESADO, ENTREGADO))
                .isInstanceOfSatisfying(ConflictException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("TRANSICION_INVALIDA");
                    assertThat(e.getMessage()).isEqualTo("No se puede pasar de Ingresado a Entregado.");
                });
        assertThatThrownBy(() -> TransicionesEstado.validar(EN_DIAGNOSTICO, LISTO_SIN_REPARAR))
                .hasMessage("No se puede pasar de En diagnóstico a Listo sin reparar.");
    }

    @Test
    void quedarseEnElMismoEstadoEsUnNoOp() {
        for (EstadoReparacion estado : EstadoReparacion.values()) {
            TransicionesEstado.validar(estado, estado);
        }
    }

    @Test
    void todoEstadoTieneEtiquetaPropia() {
        assertThat(java.util.Arrays.stream(EstadoReparacion.values()).map(EstadoReparacion::etiqueta))
                .doesNotHaveDuplicates().allSatisfy(label -> assertThat(label).isNotBlank());
    }
}
