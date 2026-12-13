package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.clientes.persistence.Cliente;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Equipo;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EquipoTipo;
import com.leonardorozza.mvgrreparacionesbackend.clientes.persistence.ClienteRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.EquipoRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.ReparacionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.EquipoService;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.equipo.EquipoRequestDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.equipo.EquipoResponseDTO;

import com.leonardorozza.mvgrreparacionesbackend.utils.mapper.EquipoMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class EquipoServiceImpl implements EquipoService {

    private final EquipoRepository equipoRepository;
    private final ClienteRepository clienteRepository;
    private final ReparacionRepository reparacionRepository;
    private final EquipoMapper equipoMapper;
    private final TenantService tenantService;

    @Override
    public EquipoResponseDTO crear(EquipoRequestDTO request) {
        Long tallerId = tenantService.currentTallerId();

        Cliente cliente = clienteRepository.findByIdAndTallerId(request.getClienteId(), tallerId)
                .orElseThrow(() -> clienteNoEncontrado(request.getClienteId()));

        Equipo equipo = equipoMapper.toEntity(request);
        equipo.setCliente(cliente);
        equipo.setTaller(tenantService.currentTallerRef());

        Equipo guardado = equipoRepository.save(equipo);
        return equipoMapper.toDTO(guardado);
    }

    @Override
    public EquipoResponseDTO actualizar(Long id, EquipoRequestDTO request) {
        Long tallerId = tenantService.currentTallerId();

        Equipo equipo = equipoRepository.findByIdAndTallerId(id, tallerId)
                .orElseThrow(() -> equipoNoEncontrado(id));

        Cliente cliente = clienteRepository.findByIdAndTallerId(request.getClienteId(), tallerId)
                .orElseThrow(() -> clienteNoEncontrado(request.getClienteId()));

        equipo.setMarca(request.getMarca());
        equipo.setModelo(request.getModelo());
        if (request.getTipo() != null) equipo.setTipo(request.getTipo());
        equipo.setImei(request.getImei());
        equipo.setColor(request.getColor());
        equipo.setDescripcion(request.getDescripcion());
        equipo.setCliente(cliente);

        return equipoMapper.toDTO(equipoRepository.save(equipo));
    }

    @Override
    @Transactional(readOnly = true)
    public EquipoResponseDTO obtenerPorId(Long id) {
        Equipo equipo = equipoRepository.findByIdAndTallerId(id, tenantService.currentTallerId())
                .orElseThrow(() -> equipoNoEncontrado(id));

        return equipoMapper.toDTO(equipo);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<EquipoResponseDTO> listar(String q, EquipoTipo tipo, Pageable pageable) {
        Page<Equipo> page = equipoRepository.search(tenantService.currentTallerId(), q, tipo, pageable);

        java.util.List<Long> ids = page.getContent().stream().map(Equipo::getId).toList();
        java.util.Map<Long, Long> conteos = ids.isEmpty()
                ? java.util.Map.of()
                : reparacionRepository.countByEquipoIds(ids).stream()
                        .collect(java.util.stream.Collectors.toMap(
                                row -> (Long) row[0], row -> (Long) row[1]));

        return page.map(equipo -> {
            EquipoResponseDTO dto = equipoMapper.toDTO(equipo);
            dto.setReparacionesCount(conteos.getOrDefault(equipo.getId(), 0L));
            return dto;
        });
    }

    @Override
    @Transactional(readOnly = true)
    public List<EquipoResponseDTO> listarPorCliente(Long clienteId) {
        Long tallerId = tenantService.currentTallerId();

        if (!clienteRepository.existsByIdAndTallerId(clienteId, tallerId)) {
            throw clienteNoEncontrado(clienteId);
        }

        return equipoRepository.findByClienteIdAndTallerId(clienteId, tallerId)
                .stream()
                .map(equipoMapper::toDTO)
                .toList();
    }

    @Override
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

    private static ResourceNotFoundException clienteNoEncontrado(Long id) {
        return new ResourceNotFoundException("CLIENTE_NO_ENCONTRADO", "Cliente no encontrado con ID: " + id);
    }

    private static ResourceNotFoundException equipoNoEncontrado(Long id) {
        return new ResourceNotFoundException("EQUIPO_NO_ENCONTRADO", "Equipo no encontrado con ID: " + id);
    }
}
