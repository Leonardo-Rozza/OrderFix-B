package com.leonardorozza.mvgrreparacionesbackend.equipos;

import com.leonardorozza.mvgrreparacionesbackend.equipos.http.EquipoRequest;
import com.leonardorozza.mvgrreparacionesbackend.shared.Textos;
import com.leonardorozza.mvgrreparacionesbackend.equipos.http.EquipoResponse;
import com.leonardorozza.mvgrreparacionesbackend.equipos.persistence.Equipo;

public final class EquipoMapper {

    private EquipoMapper() {
    }

    /** El cliente y el taller los completa el servicio. */
    public static Equipo toEntity(EquipoRequest request) {
        return Equipo.builder()
                .marca(Textos.limpiar(request.marca()))
                .modelo(Textos.limpiar(request.modelo()))
                .tipo(request.tipo() != null ? request.tipo() : EquipoTipo.OTRO)
                .imei(Textos.limpiarOpcional(request.imei()))
                .color(Textos.limpiarOpcional(request.color()))
                .descripcion(Textos.limpiarOpcional(request.descripcion()))
                .build();
    }

    public static EquipoResponse toResponse(Equipo equipo) {
        return toResponse(equipo, 0L);
    }

    public static EquipoResponse toResponse(Equipo equipo, long reparacionesCount) {
        var cliente = equipo.getCliente();
        return new EquipoResponse(
                equipo.getId(),
                equipo.getMarca(),
                equipo.getModelo(),
                equipo.getTipo(),
                equipo.getImei(),
                equipo.getColor(),
                equipo.getDescripcion(),
                cliente.getId(),
                cliente.getNombre(),
                cliente.getApellido(),
                cliente.getTelefono(),
                reparacionesCount);
    }
}
