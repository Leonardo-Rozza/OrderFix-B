package com.leonardorozza.mvgrreparacionesbackend.equipos;

import com.leonardorozza.mvgrreparacionesbackend.shared.TextoBusqueda;
import com.leonardorozza.mvgrreparacionesbackend.shared.Textos;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.clientes.persistence.Cliente;
import com.leonardorozza.mvgrreparacionesbackend.equipos.persistence.Equipo;
import com.leonardorozza.mvgrreparacionesbackend.equipos.persistence.EquipoRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import com.leonardorozza.mvgrreparacionesbackend.clientes.ClienteService;
import com.leonardorozza.mvgrreparacionesbackend.equipos.http.EquipoRequest;
import com.leonardorozza.mvgrreparacionesbackend.equipos.http.EquipoResponse;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class EquipoService {

    private final EquipoRepository equipoRepository;
    private final ClienteService clienteService;
    private final ReparacionRepository reparacionRepository;
    private final TenantService tenantService;

    public EquipoResponse crear(EquipoRequest request) {
        Cliente cliente = clienteService.obtenerEntidad(request.clienteId());

        Equipo equipo = EquipoMapper.toEntity(request);
        equipo.setCliente(cliente);
        equipo.setTaller(tenantService.currentTallerRef());

        Equipo guardado = equipoRepository.save(equipo);
        return EquipoMapper.toResponse(guardado);
    }

    public EquipoResponse actualizar(Long id, EquipoRequest request) {
        Long tallerId = tenantService.currentTallerId();

        Equipo equipo = equipoRepository.findByIdAndTallerId(id, tallerId)
                .orElseThrow(() -> equipoNoEncontrado(id));

        Cliente cliente = clienteService.obtenerEntidad(request.clienteId());

        equipo.setMarca(Textos.limpiar(request.marca()));
        equipo.setModelo(Textos.limpiar(request.modelo()));
        if (request.tipo() != null) equipo.setTipo(request.tipo());
        equipo.setImei(Textos.limpiarOpcional(request.imei()));
        equipo.setColor(Textos.limpiarOpcional(request.color()));
        equipo.setDescripcion(Textos.limpiarOpcional(request.descripcion()));
        equipo.setCliente(cliente);

        return EquipoMapper.toResponse(equipoRepository.save(equipo));
    }

    /** Equipo del taller actual para otras funcionalidades; 404 si no existe o es de otro taller. */
    @Transactional(readOnly = true)
    public Equipo obtenerEntidad(Long id) {
        return equipoRepository.findByIdAndTallerId(id, tenantService.currentTallerId())
                .orElseThrow(() -> equipoNoEncontrado(id));
    }

    /** 404 si el equipo no existe o es de otro taller. */
    @Transactional(readOnly = true)
    public void exigirExistente(Long id) {
        if (!equipoRepository.existsByIdAndTallerId(id, tenantService.currentTallerId())) {
            throw equipoNoEncontrado(id);
        }
    }

    /** Alta de un equipo para una carga rápida: sin descripción ni IMEI, tipo OTRO por defecto. */
    public Equipo crearParaCliente(String marca, String modelo, EquipoTipo tipo, Cliente cliente) {
        Equipo equipo = new Equipo();
        equipo.setMarca(marca);
        equipo.setModelo(modelo);
        equipo.setTipo(tipo != null ? tipo : EquipoTipo.OTRO);
        equipo.setCliente(cliente);
        equipo.setTaller(tenantService.currentTallerRef());
        return equipoRepository.save(equipo);
    }

    @Transactional(readOnly = true)
    public EquipoResponse obtenerPorId(Long id) {
        Equipo equipo = equipoRepository.findByIdAndTallerId(id, tenantService.currentTallerId())
                .orElseThrow(() -> equipoNoEncontrado(id));

        return EquipoMapper.toResponse(equipo);
    }

    @Transactional(readOnly = true)
    public Page<EquipoResponse> listar(String q, EquipoTipo tipo, Pageable pageable) {
        Page<Equipo> page = equipoRepository.search(
                tenantService.currentTallerId(), TextoBusqueda.patron(q), tipo, pageable);

        java.util.List<Long> ids = page.getContent().stream().map(Equipo::getId).toList();
        java.util.Map<Long, Long> conteos = ids.isEmpty()
                ? java.util.Map.of()
                : reparacionRepository.countByEquipoIds(ids).stream()
                        .collect(java.util.stream.Collectors.toMap(
                                row -> (Long) row[0], row -> (Long) row[1]));

        return page.map(equipo -> {
            return EquipoMapper.toResponse(equipo, conteos.getOrDefault(equipo.getId(), 0L));
        });
    }

    @Transactional(readOnly = true)
    public List<EquipoResponse> listarPorCliente(Long clienteId) {
        Long tallerId = tenantService.currentTallerId();

        clienteService.obtenerEntidad(clienteId);

        return equipoRepository.findByClienteIdAndTallerId(clienteId, tallerId)
                .stream()
                .map(EquipoMapper::toResponse)
                .toList();
    }

    public void eliminar(Long id) {
        Long tallerId = tenantService.currentTallerId();
        Equipo equipo = equipoRepository.findByIdAndTallerId(id, tallerId)
                .orElseThrow(() -> equipoNoEncontrado(id));

        if (reparacionRepository.existsByEquipoIdAndTallerId(id, tallerId)) {
            throw new ConflictException(
                    "EQUIPO_CON_REPARACIONES",
                    "No se puede eliminar el equipo porque tiene reparaciones asociadas.");
        }

        equipoRepository.delete(equipo);
    }

    private static ResourceNotFoundException equipoNoEncontrado(Long id) {
        return new ResourceNotFoundException("EQUIPO_NO_ENCONTRADO", "Equipo no encontrado con ID: " + id);
    }
}
