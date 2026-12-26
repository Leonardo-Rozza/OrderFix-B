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
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.RespondidoPor;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoItemPresupuesto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoPresupuesto;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.TransicionesEstado;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.PresupuestoRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.presupuesto.ItemPresupuestoDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.presupuesto.PresupuestoPublicoDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.presupuesto.PresupuestoRequestDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.presupuesto.PresupuestoResponseDTO;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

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
    private final PresupuestoRespondidoNotifier respondidoNotifier;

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
        return toDTO(responderInterno(presupuesto, aprobar, RespondidoPor.TALLER, false));
    }

    // ===== Lado cliente (público, vía código de seguimiento) =====

    public PresupuestoPublicoDTO responderPorCodigo(String codigo, Long presupuestoId, boolean aprobar) {
        Reparacion reparacion = reparacionRepository
                .findByCodigoSeguimientoAndTallerActivoTrue(CodigoSeguimiento.normalizar(codigo))
                .orElseThrow(() -> new ResourceNotFoundException("No encontramos una reparación con ese código."));

        requirePublicOperational(reparacion);
        if (reparacion.linkPublicoVencido(LocalDateTime.now())) {
            // The link no longer shows the repair, so it cannot be answered through either.
            throw new ResourceNotFoundException("No encontramos una reparación con ese código.");
        }
        Reparacion bloqueada = bloquearReparacion(reparacion.getId(), reparacion.getTaller().getId());
        // The initial code lookup may have cached repair state before waiting for the lock.
        entityManager.refresh(bloqueada);
        Presupuesto presupuesto = presupuestoRepository
                .findFirstByReparacionIdOrderByCreatedAtDescIdDesc(bloqueada.getId())
                .filter(actual -> actual.getId().equals(presupuestoId))
                .orElseThrow(() -> new ConflictException("PRESUPUESTO_DESACTUALIZADO",
                        "El presupuesto cambió. Actualiza el seguimiento y revisa la propuesta antes de responder."));

        if (presupuesto.getEstado() != EstadoPresupuesto.PENDIENTE) {
            // A double tap or a reload re-sends the same answer: report the current state. The opposite
            // answer must never overwrite a decision.
            boolean mismaDecision = presupuesto.getEstado() == (aprobar
                    ? EstadoPresupuesto.APROBADO : EstadoPresupuesto.RECHAZADO);
            if (mismaDecision) return PresupuestoPublicoDTO.de(toDTO(presupuesto));
            throw new ConflictException("PRESUPUESTO_YA_RESPONDIDO",
                    "Este presupuesto ya fue respondido. Si querés cambiar tu respuesta, contactá al taller.");
        }
        bloqueada.getEstado().exigirAbierta();

        Presupuesto respondido = responderInterno(presupuesto, aprobar, RespondidoPor.CLIENTE, true);
        avisarAlTitularTrasCommit(bloqueada, respondido, aprobar);
        return PresupuestoPublicoDTO.de(toDTO(respondido));
    }

    private void avisarAlTitularTrasCommit(Reparacion reparacion, Presupuesto presupuesto, boolean aprobar) {
        var aviso = new PresupuestoRespondidoNotifier.Aviso(
                reparacion.getTaller().getId(), reparacion.getId(), reparacion.getCodigoSeguimiento(),
                (reparacion.getEquipo().getMarca() + " " + reparacion.getEquipo().getModelo()).trim(),
                aprobar, presupuesto.getFechaRespuesta());
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            respondidoNotifier.notificar(aviso);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { respondidoNotifier.notificar(aviso); }
        });
    }

    /** Último presupuesto de la reparación (para mostrar en el seguimiento público). Puede ser null. */
    @Transactional(readOnly = true)
    public PresupuestoPublicoDTO ultimoDeReparacion(Long reparacionId) {
        Reparacion reparacion = reparacionRepository.findById(reparacionId)
                .orElseThrow(() -> new ResourceNotFoundException("No encontramos una reparación con ese código."));
        requirePublicOperational(reparacion);
        return presupuestoRepository.findFirstByReparacionIdOrderByCreatedAtDescIdDesc(reparacionId)
                .map(p -> PresupuestoPublicoDTO.de(toDTO(p)))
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

    /**
     * @param exigirTransicionLegal public answers refuse (409) when the repair cannot move to the state the
     *                              answer implies, instead of recording a decision the repair ignores
     */
    private Presupuesto responderInterno(Presupuesto presupuesto, boolean aprobar, RespondidoPor autor,
                                         boolean exigirTransicionLegal) {
        if (presupuesto.getEstado() != EstadoPresupuesto.PENDIENTE) {
            throw new BadRequestException("El presupuesto ya fue respondido.");
        }
        if (presupuesto.isVencido()) {
            throw new BadRequestException("El presupuesto está vencido; generá uno nuevo (re-presupuestar).");
        }
        Reparacion reparacion = presupuesto.getReparacion();
        EstadoReparacion destino = estadoTrasResponder(presupuesto.getTipo(), aprobar);
        if (exigirTransicionLegal && reparacion.getEstado() != destino
                && !TransicionesEstado.permitida(reparacion.getEstado(), destino)) {
            throw new ConflictException("PRESUPUESTO_NO_RESPONDIBLE",
                    "Este presupuesto ya no se puede responder desde el seguimiento porque la reparación "
                            + "cambió de estado. Contactá al taller.");
        }

        // Computed before any change so an out-of-range estimate leaves everything untouched.
        BigDecimal precioAprobado = aprobar ? precioTrasAprobar(reparacion, presupuesto) : null;

        presupuesto.setEstado(aprobar ? EstadoPresupuesto.APROBADO : EstadoPresupuesto.RECHAZADO);
        presupuesto.setFechaRespuesta(LocalDateTime.now());
        presupuesto.setRespondidoPor(autor);
        Presupuesto guardado = presupuestoRepository.save(presupuesto);

        if (aprobar) {
            reparacion.setPrecioEstimado(precioAprobado);
            reparacionRepository.save(reparacion);
        }
        intentarTransicion(reparacion, destino);
        return guardado;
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
        boolean sinDesglose = items.stream().anyMatch(i -> i.tipoItem() == TipoItemPresupuesto.SIN_DESGLOSE);
        if (sinDesglose && (items.size() > 1 || items.getFirst().cantidad() != 1)) {
            throw new BadRequestException("Un presupuesto sin desglose lleva un único precio total.");
        }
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
        if (reparacion.getEstado() == destino) {
            // Already waiting for the answer: the customer has not seen this new budget, so the wait starts again.
            reparacion.reiniciarEspera();
            reparacionRepository.save(reparacion);
            return;
        }
        intentarTransicion(reparacion, destino);
    }

    /** Aprobar → EN_PROCESO; rechazar original → LISTO_SIN_REPARAR; rechazar adicional → EN_PROCESO. */
    private static EstadoReparacion estadoTrasResponder(TipoPresupuesto tipo, boolean aprobar) {
        if (aprobar) {
            return EstadoReparacion.EN_PROCESO;
        }
        return (tipo == TipoPresupuesto.ADICIONAL)
                ? EstadoReparacion.EN_PROCESO          // se sigue con lo ya aprobado
                : EstadoReparacion.LISTO_SIN_REPARAR;  // rechazó el trabajo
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
                p.getRespondidoPor(),
                p.getCreatedAt()
        );
    }
}
