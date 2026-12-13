package com.leonardorozza.mvgrreparacionesbackend.clientes;

import com.leonardorozza.mvgrreparacionesbackend.clientes.http.ClienteRequest;
import com.leonardorozza.mvgrreparacionesbackend.clientes.http.ClienteResponse;
import com.leonardorozza.mvgrreparacionesbackend.clientes.persistence.Cliente;

import java.time.LocalDateTime;

public final class ClienteMapper {

    private ClienteMapper() {
    }

    public static Cliente toEntity(ClienteRequest request) {
        return Cliente.builder()
                .nombre(request.nombre())
                .apellido(request.apellido())
                .telefono(request.telefono())
                .email(request.email())
                .direccion(request.direccion())
                .build();
    }

    /** Sin agregados: contadores en cero y sin última visita. */
    public static ClienteResponse toResponse(Cliente cliente) {
        return toResponse(cliente, 0L, 0L, null);
    }

    public static ClienteResponse toResponse(
            Cliente cliente, long equiposCount, long reparacionesCount, LocalDateTime ultimaVisita) {
        return new ClienteResponse(
                cliente.getId(),
                cliente.getNombre(),
                cliente.getApellido(),
                cliente.getTelefono(),
                cliente.getEmail(),
                cliente.getDireccion(),
                equiposCount,
                reparacionesCount,
                ultimaVisita);
    }
}
