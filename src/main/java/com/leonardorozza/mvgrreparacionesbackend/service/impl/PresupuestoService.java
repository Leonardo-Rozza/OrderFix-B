package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureBlockedException;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureGate;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.ItemPresupuesto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Presupuesto;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoPresupuesto;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoItemPresupuesto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoPresupuesto;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.TransicionesEstado;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.PresupuestoRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.presupuesto.ItemPresupuestoDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.presupuesto.PresupuestoRequestDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.presupuesto.PresupuestoResponseDTO;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class PresupuestoService {

    private final PresupuestoRepository presupuestoRepository;
    private final ReparacionRepository reparacionRepository;
    private final TenantService tenantService;
    private final WorkshopClosureGate closureGate;
    private final EntityManager entityManager;

    /** Límite de las columnas numeric(10,2) (total del presupuesto y precio estimado). */
    private static final BigDecimal TOTAL_MAXIMO = new BigDecimal("99999999.99");

    @Value("${presupuesto.validez-dias-default:7}")
    private int validezDiasDefault;

    // ===== Lado taller (autenticado) =====

    public PresupuestoResponseDTO crear(Long reparacionId, PresupuestoRequestDTO request) {
        Long tallerId = tenantService.currentTallerId();
        Reparacion reparacion = bloquearReparacion(reparacionId, tallerId);
        reparacion.getEstado().exigirAbierta();

        TipoPresupuesto tipo = request.getTipo() != null ? request.getTipo() : TipoPresupuesto.ORIGINAL;
        int validezDias = request.getValidezDias() != null ? request.getValidezDias() : validezDiasDefault;

        Presupuesto presupuesto = construir(reparacion, mapItems(request.getItems()), tipo,
                validezDias, request.getObservaciones());
        Presupuesto guardado = presupuestoRepository.save(presupuesto);

        // Auto-estado de la reparación (best-effort: solo si la transición es legal)
        moverEstadoAlCrear(reparacion, tipo);

        return toDTO(guardado);
    }

    /**
     * Re-presupuestar: clona un presupuesto (típicamente vencido) en uno nuevo PENDIENTE
     * con validez fresca. Si el request trae ítems nuevos, los usa (precios actualizados);
     * si no, copia los del original.
     */
    public PresupuestoResponseDTO represupuestar(Long reparacionId, Long presupuestoId, PresupuestoRequestDTO request) {
        Long tallerId = tenantService.currentTallerId();
        Reparacion reparacion = bloquearReparacion(reparacionId, tallerId);
        reparacion.getEstado().exigirAbierta();
        Presupuesto original = presupuestoRepository
                .findByIdAndReparacionIdAndTallerId(presupuestoId, reparacionId, tallerId)
                .orElseThrow(() -> new ResourceNotFoundException("Presupuesto no encontrado con ID: " + presupuestoId));

        boolean traeItems = request != null && request.getItems() != null && !request.getItems().isEmpty();
        List<ItemPresupuesto> items = traeItems ? mapItems(request.getItems()) : copiarItems(original.getItems());

        TipoPresupuesto tipo = (request != null && request.getTipo() != null) ? request.getTipo() : original.getTipo();
        int validezDias = (request != null && request.getValidezDias() != null)
                ? request.getValidezDias() : validezDiasDefault;
        String observaciones = (request != null && request.getObservaciones() != null)
                ? request.getObservaciones() : original.getObservaciones();

        Presupuesto nuevo = presupuestoRepository.save(
                construir(reparacion, items, tipo, validezDias, observaciones));
        moverEstadoAlCrear(reparacion, tipo);
        return toDTO(nuevo);
    }

    @Transactional(readOnly = true)
    public List<PresupuestoResponseDTO> listarPorReparacion(Long reparacionId) {
        Long tallerId = tenantService.currentTallerId();
        if (!reparacionRepository.existsByIdAndTallerId(reparacionId, tallerId)) {
            throw new ResourceNotFoundException("Reparación no encontrada con ID: " + reparacionId);
        }
        return presupuestoRepository.findByReparacionIdAndTallerIdOrderByCreatedAtDescIdDesc(reparacionId, tallerId)
                .stream().map(this::toDTO).toList();
    }

    /** El taller responde el presupuesto (ej: el cliente lo aprueba en persona). */
    public PresupuestoResponseDTO responder(Long reparacionId, Long presupuestoId, boolean aprobar) {
        Long tallerId = tenantService.currentTallerId();
        bloquearReparacion(reparacionId, tallerId).getEstado().exigirAbierta();
        Presupuesto presupuesto = presupuestoRepository
                .findByIdAndReparacionIdAndTallerId(presupuestoId, reparacionId, tallerId)
                .orElseThrow(() -> new ResourceNotFoundException("Presupuesto no encontrado con ID: " + presupuestoId));
        boolean esElUltimo = presupuestoRepository
                .findFirstByReparacionIdOrderByCreatedAtDescIdDesc(reparacionId)
                .filter(ultimo -> ultimo.getId().equals(presupuesto.getId()))
                .isPresent();
        if (!esElUltimo) {
            throw new ConflictException("PRESUPUESTO_DESACTUALIZADO",
                    "Este presupuesto fue reemplazado por uno más nuevo. Respondé el último.");
        }
        return responderInterno(presupuesto, aprobar);
    }

    // ===== Lado cliente (público, vía código de seguimiento) =====

    public PresupuestoResponseDTO responderPorCodigo(String codigo, Long presupuestoId, boolean aprobar) {
        Reparacion reparacion = reparacionRepository.findByCodigoSeguimientoAndTallerActivoTrue(codigo)
                .orElseThrow(() -> new ResourceNotFoundException("No encontramos una reparación con ese código."));

        requirePublicOperational(reparacion);
        Reparacion bloqueada = bloquearReparacion(reparacion.getId(), reparacion.getTaller().getId());
        // The initial code lookup may have cached repair state before waiting for the lock.
        entityManager.refresh(bloqueada);
        bloqueada.getEstado().exigirAbierta();
        Presupuesto presupuesto = presupuestoRepository
                .findFirstByReparacionIdOrderByCreatedAtDescIdDesc(bloqueada.getId())
                .filter(actual -> actual.getId().equals(presupuestoId))
                .orElseThrow(() -> new ConflictException("PRESUPUESTO_DESACTUALIZADO",
                        "El presupuesto cambió. Actualiza el seguimiento y revisa la propuesta antes de responder."));

        return responderInterno(presupuesto, aprobar);
    }

    /** Último presupuesto de la reparación (para mostrar en el seguimiento público). Puede ser null. */
    @Transactional(readOnly = true)
    public PresupuestoResponseDTO ultimoDeReparacion(Long reparacionId) {
        Reparacion reparacion = reparacionRepository.findById(reparacionId)
                .orElseThrow(() -> new ResourceNotFoundException("No encontramos una reparación con ese código."));
        requirePublicOperational(reparacion);
        return presupuestoRepository.findFirstByReparacionIdOrderByCreatedAtDescIdDesc(reparacionId)
                .map(this::toDTO)
                .orElse(null);
    }

    // ===== Helpers =====

    private Reparacion bloquearReparacion(Long reparacionId, Long tallerId) {
        return reparacionRepository.findByIdAndTallerIdForUpdate(reparacionId, tallerId)
                .orElseThrow(() -> new ResourceNotFoundException("Reparación no encontrada con ID: " + reparacionId));
    }

    private void requirePublicOperational(Reparacion reparacion) {
        try {
            closureGate.requireOperational(reparacion.getTaller().getId());
        } catch (WorkshopClosureBlockedException closed) {
            throw new ResourceNotFoundException("No encontramos una reparación con ese código.");
        }
    }

    private PresupuestoResponseDTO responderInterno(Presupuesto presupuesto, boolean aprobar) {
        if (presupuesto.getEstado() != EstadoPresupuesto.PENDIENTE) {
            throw new BadRequestException("El presupuesto ya fue respondido.");
        }
        if (presupuesto.isVencido()) {
            throw new BadRequestException("El presupuesto está vencido; generá uno nuevo (re-presupuestar).");
        }

        // Computed before any change so an out-of-range estimate leaves everything untouched.
        BigDecimal precioAprobado = aprobar ? precioTrasAprobar(presupuesto.getReparacion(), presupuesto) : null;

        presupuesto.setEstado(aprobar ? EstadoPresupuesto.APROBADO : EstadoPresupuesto.RECHAZADO);
        presupuesto.setFechaRespuesta(LocalDateTime.now());
        Presupuesto guardado = presupuestoRepository.save(presupuesto);

        if (aprobar) {
            presupuesto.getReparacion().setPrecioEstimado(precioAprobado);
            reparacionRepository.save(presupuesto.getReparacion());
        }
        moverEstadoAlResponder(presupuesto.getReparacion(), presupuesto.getTipo(), aprobar);
        return toDTO(guardado);
    }

    /**
     * Aprobado: ORIGINAL fija el precio estimado; ADICIONAL se suma al actual (null cuenta como 0).
     * The estimate shares the numeric(10,2) limit of the budget total.
     */
    private BigDecimal precioTrasAprobar(Reparacion reparacion, Presupuesto presupuesto) {
        BigDecimal base = presupuesto.getTipo() == TipoPresupuesto.ADICIONAL && reparacion.getPrecioEstimado() != null
                ? reparacion.getPrecioEstimado() : BigDecimal.ZERO;
        BigDecimal nuevo = base.add(presupuesto.getTotal());
        if (nuevo.compareTo(TOTAL_MAXIMO) > 0) {
            throw new BadRequestException("Con este adicional el precio estimado supera el máximo permitido.");
        }
        return nuevo;
    }

    private Presupuesto construir(Reparacion reparacion, List<ItemPresupuesto> items, TipoPresupuesto tipo,
                                  int validezDias, String observaciones) {
        BigDecimal total = calcularTotal(items);
        if (total.compareTo(TOTAL_MAXIMO) > 0) {
            throw new BadRequestException("El total del presupuesto supera el máximo permitido.");
        }
        return Presupuesto.builder()
                .reparacion(reparacion)
                .taller(tenantService.currentTallerRef())
                .estado(EstadoPresupuesto.PENDIENTE)
                .tipo(tipo)
                .items(new ArrayList<>(items))
                .total(total)
                .validezDias(validezDias)
                .validoHasta(LocalDateTime.now().plusDays(validezDias))
                .observaciones(observaciones)
                .build();
    }

    private List<ItemPresupuesto> mapItems(List<ItemPresupuestoDTO> items) {
        return items.stream()
                .map(i -> {
                    TipoItemPresupuesto tipoItem = i.tipoItem() != null ? i.tipoItem() : TipoItemPresupuesto.MANO_DE_OBRA;
                    return ItemPresupuesto.builder()
                            .descripcion(i.descripcion())
                            .cantidad(i.cantidad())
                            .precioUnitario(i.precioUnitario())
                            .tipoItem(tipoItem)
                            .calidad(tipoItem == TipoItemPresupuesto.REPUESTO ? i.calidad() : null)
                            .build();
                })
                .toList();
    }

    private List<ItemPresupuesto> copiarItems(List<ItemPresupuesto> items) {
        return items.stream()
                .map(i -> ItemPresupuesto.builder()
                        .descripcion(i.getDescripcion())
                        .cantidad(i.getCantidad())
                        .precioUnitario(i.getPrecioUnitario())
                        .tipoItem(i.getTipoItem())
                        .calidad(i.getCalidad())
                        .build())
                .toList();
    }

    /** Crear ORIGINAL → PRESUPUESTADO; crear ADICIONAL → ESPERANDO_ADICIONAL (si la transición es legal). */
    private void moverEstadoAlCrear(Reparacion reparacion, TipoPresupuesto tipo) {
        EstadoReparacion destino = (tipo == TipoPresupuesto.ADICIONAL)
                ? EstadoReparacion.ESPERANDO_ADICIONAL
                : EstadoReparacion.PRESUPUESTADO;
        intentarTransicion(reparacion, destino);
    }

    /** Aprobar → EN_PROCESO; rechazar original → LISTO_SIN_REPARAR; rechazar adicional → EN_PROCESO. */
    private void moverEstadoAlResponder(Reparacion reparacion, TipoPresupuesto tipo, boolean aprobar) {
        EstadoReparacion destino;
        if (aprobar) {
            destino = EstadoReparacion.EN_PROCESO;
        } else {
            destino = (tipo == TipoPresupuesto.ADICIONAL)
                    ? EstadoReparacion.EN_PROCESO          // se sigue con lo ya aprobado
                    : EstadoReparacion.LISTO_SIN_REPARAR;  // rechazó el trabajo
        }
        intentarTransicion(reparacion, destino);
    }

    private void intentarTransicion(Reparacion reparacion, EstadoReparacion destino) {
        if (reparacion.getEstado() != destino
                && TransicionesEstado.permitida(reparacion.getEstado(), destino)) {
            reparacion.setEstado(destino);
            reparacionRepository.save(reparacion);
        }
    }

    private BigDecimal calcularTotal(List<ItemPresupuesto> items) {
        return items.stream()
                .map(this::subtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal totalPorTipo(List<ItemPresupuesto> items, TipoItemPresupuesto tipoItem) {
        return items.stream()
                .filter(i -> i.getTipoItem() == tipoItem)
                .map(this::subtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal subtotal(ItemPresupuesto i) {
        return i.getPrecioUnitario().multiply(BigDecimal.valueOf(i.getCantidad()));
    }

    private PresupuestoResponseDTO toDTO(Presupuesto p) {
        List<ItemPresupuestoDTO> items = p.getItems().stream()
                .map(i -> new ItemPresupuestoDTO(i.getDescripcion(), i.getCantidad(),
                        i.getPrecioUnitario(), i.getTipoItem(), i.getCalidad()))
                .toList();
        return new PresupuestoResponseDTO(
                p.getId(),
                p.getReparacion().getId(),
                p.getEstadoEfectivo(),
                p.getTipo(),
                items,
                p.getTotal(),
                totalPorTipo(p.getItems(), TipoItemPresupuesto.MANO_DE_OBRA),
                totalPorTipo(p.getItems(), TipoItemPresupuesto.REPUESTO),
                p.getValidezDias(),
                p.getValidoHasta(),
                p.isVencido(),
                p.getObservaciones(),
                p.getFechaRespuesta(),
                p.getCreatedAt()
        );
    }
}
