package com.leonardorozza.mvgrreparacionesbackend.clientes;

import com.leonardorozza.mvgrreparacionesbackend.shared.TextoBusqueda;
import com.leonardorozza.mvgrreparacionesbackend.shared.Textos;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.clientes.persistence.Cliente;
import com.leonardorozza.mvgrreparacionesbackend.clientes.persistence.ClienteRepository;
import com.leonardorozza.mvgrreparacionesbackend.equipos.persistence.EquipoRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import com.leonardorozza.mvgrreparacionesbackend.clientes.http.ClienteRequest;
import com.leonardorozza.mvgrreparacionesbackend.clientes.http.ClienteResponse;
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
public class ClienteService {

    private final ClienteRepository clienteRepository;
    private final EquipoRepository equipoRepository;
    private final ReparacionRepository reparacionRepository;
    private final TenantService tenantService;

    public ClienteResponse crear(ClienteRequest request) {
        Long tallerId = tenantService.currentTallerId();

        ClienteRequest datos = normalizar(request);
        exigirTelefonoLibre(tallerId, datos.telefono(), null);
        exigirEmailLibre(tallerId, datos.email(), null);

        Cliente cliente = ClienteMapper.toEntity(datos);
        cliente.setTaller(tenantService.currentTallerRef());
        clienteRepository.save(cliente);
        return ClienteMapper.toResponse(cliente);
    }

    public ClienteResponse actualizar(Long id, ClienteRequest request) {
        Long tallerId = tenantService.currentTallerId();
        Cliente cliente = clienteRepository.findByIdAndTallerId(id, tallerId)
                .orElseThrow(() -> clienteNoEncontrado(id));
        ClienteRequest datos = normalizar(request);

        // Un teléfono legado que no cumple la regla actual se puede conservar; solo se exige el
        // formato cuando el valor cambia.
        if (!Objects.equals(cliente.getTelefono(), datos.telefono())
                && datos.telefono() != null
                && !datos.telefono().matches(TelefonoValido.REGEX)) {
            throw new BadRequestException("VALIDACION_FALLIDA",
                    "telefono: " + TelefonoValido.MENSAJE,
                    Map.of("campos", Map.of("telefono", TelefonoValido.MENSAJE)));
        }

        // Only a changed number or email is checked: customers saved before these rules may already
        // share digits or an email differing in case, and must stay editable.
        if (!Textos.soloDigitos(cliente.getTelefono()).equals(Textos.soloDigitos(datos.telefono()))) {
            exigirTelefonoLibre(tallerId, datos.telefono(), id);
        }
        if (!mismoEmail(cliente.getEmail(), datos.email())) {
            exigirEmailLibre(tallerId, datos.email(), id);
        }

        cliente.setNombre(datos.nombre());
        cliente.setApellido(datos.apellido());
        cliente.setTelefono(datos.telefono());
        cliente.setEmail(datos.email());
        cliente.setDireccion(datos.direccion());

        return ClienteMapper.toResponse(cliente);
    }

    /** Cliente del taller actual para otras funcionalidades; 404 si no existe o es de otro taller. */
    @Transactional(readOnly = true)
    public Cliente obtenerEntidad(Long id) {
        return clienteRepository.findByIdAndTallerId(id, tenantService.currentTallerId())
                .orElseThrow(() -> clienteNoEncontrado(id));
    }

    /** Cliente usado por una carga rápida y si hubo que crearlo. */
    public record ClienteIngreso(Cliente cliente, boolean nuevo) {
    }

    /**
     * Reutiliza el cliente del taller con ese teléfono (evita duplicados) o lo crea con los datos mínimos.
     * El apellido es NOT NULL en la base; en la carga rápida puede venir vacío y completarse luego.
     */
    public ClienteIngreso obtenerOCrearPorTelefono(String nombre, String apellido, String telefono) {
        Long tallerId = tenantService.currentTallerId();
        String digitos = Textos.soloDigitos(telefono);
        // Legacy data may hold several customers with the same digits: reuse the oldest, always.
        Cliente existente = digitos.isEmpty() ? null
                : clienteRepository.findByTelefonoDigitos(tallerId, digitos).stream().findFirst().orElse(null);
        if (existente != null) {
            return new ClienteIngreso(existente, false);
        }
        Cliente cliente = new Cliente();
        cliente.setNombre(nombre);
        cliente.setApellido(apellido != null ? apellido : "");
        cliente.setTelefono(telefono);
        cliente.setTaller(tenantService.currentTallerRef());
        return new ClienteIngreso(clienteRepository.save(cliente), true);
    }

    @Transactional(readOnly = true)
    public ClienteResponse obtenerPorId(Long id) {
        Cliente cliente = clienteRepository.findByIdAndTallerId(id, tenantService.currentTallerId())
                .orElseThrow(() -> clienteNoEncontrado(id));
        return ClienteMapper.toResponse(cliente);
    }

    @Transactional(readOnly = true)
    public Page<ClienteResponse> listar(String q, Pageable pageable) {
        Page<Cliente> page = clienteRepository.search(tenantService.currentTallerId(), TextoBusqueda.patron(q), pageable);

        List<Long> ids = page.getContent().stream().map(Cliente::getId).toList();

        Map<Long, Long> equiposPorCliente = ids.isEmpty() ? Map.of()
                : equipoRepository.countByClienteIds(ids).stream()
                        .collect(Collectors.toMap(r -> (Long) r[0], r -> (Long) r[1]));

        // [clienteId, count, maxCreatedAt]
        Map<Long, Object[]> repPorCliente = ids.isEmpty() ? Map.of()
                : reparacionRepository.agregadoPorCliente(ids).stream()
                        .collect(Collectors.toMap(r -> (Long) r[0], r -> r));

        return page.map(cliente -> {
            Object[] agg = repPorCliente.get(cliente.getId());
            return ClienteMapper.toResponse(
                    cliente,
                    equiposPorCliente.getOrDefault(cliente.getId(), 0L),
                    agg != null ? (Long) agg[1] : 0L,
                    agg != null ? (LocalDateTime) agg[2] : null);
        });
    }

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

    private static ClienteRequest normalizar(ClienteRequest request) {
        return new ClienteRequest(
                Textos.limpiar(request.nombre()),
                Textos.limpiar(request.apellido()),
                Textos.limpiar(request.telefono()),
                Textos.limpiarOpcional(request.email()),
                Textos.limpiarOpcional(request.direccion()));
    }

    /** Two phones with the same digits are the same customer, whatever their formatting. */
    private void exigirTelefonoLibre(Long tallerId, String telefono, Long propioId) {
        String digitos = Textos.soloDigitos(telefono);
        if (digitos.isEmpty()) return;
        boolean ocupado = clienteRepository.findByTelefonoDigitos(tallerId, digitos).stream()
                .anyMatch(c -> !Objects.equals(c.getId(), propioId));
        if (ocupado) {
            throw new ConflictException(
                    "CLIENTE_TELEFONO_DUPLICADO", "Ya existe un cliente con ese teléfono.");
        }
    }

    private static boolean mismoEmail(String actual, String nuevo) {
        return actual == null ? nuevo == null : actual.trim().equalsIgnoreCase(nuevo == null ? "" : nuevo);
    }

    private void exigirEmailLibre(Long tallerId, String email, Long propioId) {
        if (email == null) return;
        boolean ocupado = clienteRepository.findIdsByEmailIgnoreCase(tallerId, email).stream()
                .anyMatch(otro -> !Objects.equals(otro, propioId));
        if (ocupado) {
            throw new ConflictException(
                    "CLIENTE_EMAIL_DUPLICADO", "Ya existe un cliente con ese email.");
        }
    }

    private static ResourceNotFoundException clienteNoEncontrado(Long id) {
        return new ResourceNotFoundException("CLIENTE_NO_ENCONTRADO", "Cliente no encontrado con ID: " + id);
    }
}
