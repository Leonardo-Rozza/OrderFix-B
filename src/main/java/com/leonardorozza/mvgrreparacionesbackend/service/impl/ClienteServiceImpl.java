package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Cliente;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.ClienteRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.EquipoRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.ReparacionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.ClienteService;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.cliente.ClienteRequestDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.cliente.ClienteResponseDTO;
import com.leonardorozza.mvgrreparacionesbackend.utils.mapper.ClienteMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.TelefonoValido;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
public class ClienteServiceImpl implements ClienteService {

    private final ClienteRepository clienteRepository;
    private final EquipoRepository equipoRepository;
    private final ReparacionRepository reparacionRepository;
    private final ClienteMapper clienteMapper;
    private final TenantService tenantService;

    @Override
    public ClienteResponseDTO crear(ClienteRequestDTO request) {
        Long tallerId = tenantService.currentTallerId();

        if (clienteRepository.existsByTelefonoAndTallerId(request.getTelefono(), tallerId)) {
            throw new BadRequestException(
                    "CLIENTE_TELEFONO_DUPLICADO", "Ya existe un cliente con ese teléfono.");
        }

        Cliente cliente = clienteMapper.toEntity(request);
        cliente.setTaller(tenantService.currentTallerRef());
        clienteRepository.save(cliente);
        return clienteMapper.toDTO(cliente);
    }

    @Override
    public ClienteResponseDTO actualizar(Long id, ClienteRequestDTO request) {
        Cliente cliente = clienteRepository.findByIdAndTallerId(id, tenantService.currentTallerId())
                .orElseThrow(() -> clienteNoEncontrado(id));

        // Un teléfono legado que no cumple la regla actual se puede conservar; solo se exige el
        // formato cuando el valor cambia.
        if (!Objects.equals(cliente.getTelefono(), request.getTelefono())
                && request.getTelefono() != null
                && !request.getTelefono().matches(TelefonoValido.REGEX)) {
            throw new BadRequestException("VALIDACION_FALLIDA",
                    "telefono: " + TelefonoValido.MENSAJE,
                    Map.of("campos", Map.of("telefono", TelefonoValido.MENSAJE)));
        }

        cliente.setNombre(request.getNombre());
        cliente.setApellido(request.getApellido());
        cliente.setTelefono(request.getTelefono());
        cliente.setEmail(request.getEmail());
        cliente.setDireccion(request.getDireccion());

        return clienteMapper.toDTO(cliente);
    }

    @Override
    @Transactional(readOnly = true)
    public ClienteResponseDTO obtenerPorId(Long id) {
        Cliente cliente = clienteRepository.findByIdAndTallerId(id, tenantService.currentTallerId())
                .orElseThrow(() -> clienteNoEncontrado(id));
        return clienteMapper.toDTO(cliente);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ClienteResponseDTO> listar(String q, Pageable pageable) {
        Page<Cliente> page = clienteRepository.search(tenantService.currentTallerId(), q, pageable);

        List<Long> ids = page.getContent().stream().map(Cliente::getId).toList();

        Map<Long, Long> equiposPorCliente = ids.isEmpty() ? Map.of()
                : equipoRepository.countByClienteIds(ids).stream()
                        .collect(Collectors.toMap(r -> (Long) r[0], r -> (Long) r[1]));

        // [clienteId, count, maxCreatedAt]
        Map<Long, Object[]> repPorCliente = ids.isEmpty() ? Map.of()
                : reparacionRepository.agregadoPorCliente(ids).stream()
                        .collect(Collectors.toMap(r -> (Long) r[0], r -> r));

        return page.map(cliente -> {
            ClienteResponseDTO dto = clienteMapper.toDTO(cliente);
            dto.setEquiposCount(equiposPorCliente.getOrDefault(cliente.getId(), 0L));
            Object[] agg = repPorCliente.get(cliente.getId());
            if (agg != null) {
                dto.setReparacionesCount((Long) agg[1]);
                dto.setUltimaVisita((LocalDateTime) agg[2]);
            }
            return dto;
        });
    }

    @Override
    public void eliminar(Long id) {
        Long tallerId = tenantService.currentTallerId();
        Cliente cliente = clienteRepository.findByIdAndTallerId(id, tallerId)
                .orElseThrow(() -> clienteNoEncontrado(id));

        if (equipoRepository.existsByClienteIdAndTallerId(id, tallerId)) {
            throw new ConflictException(
                    "CLIENTE_CON_EQUIPOS",
                    "No se puede eliminar el cliente porque tiene equipos asociados.");
        }

        clienteRepository.delete(cliente);
    }

    private static ResourceNotFoundException clienteNoEncontrado(Long id) {
        return new ResourceNotFoundException("CLIENTE_NO_ENCONTRADO", "Cliente no encontrado con ID: " + id);
    }
}
