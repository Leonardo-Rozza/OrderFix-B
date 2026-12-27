package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.equipos.EquipoService;
import com.leonardorozza.mvgrreparacionesbackend.equipos.persistence.Equipo;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.CobroRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.ReparacionRequest;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.ReparacionResponse;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.RepuestoService;
import com.leonardorozza.mvgrreparacionesbackend.service.finanzas.CobroInvariantPolicy;
import com.leonardorozza.mvgrreparacionesbackend.service.finanzas.EstadoCuentaOrden;
import com.leonardorozza.mvgrreparacionesbackend.service.notification.RepairReadyEmailEnqueuer;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static com.leonardorozza.mvgrreparacionesbackend.reparaciones.ReparacionErrores.ordenCerrada;
import static com.leonardorozza.mvgrreparacionesbackend.reparaciones.ReparacionErrores.reparacionNoEncontrada;

/**
 * Cambios sobre una orden existente: edición, cambio de estado y baja. Toda escritura toma la fila de la
 * orden con lock ({@code FOR UPDATE}) antes de decidir.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class ReparacionEdicionService {

    private final ReparacionRepository reparacionRepository;
    private final EquipoService equipoService;
    private final CobroRepository cobroRepository;
    private final ReparacionReglas reglas;
    private final TenantService tenantService;
    private final CobroInvariantPolicy cobroInvariantPolicy;
    private final RepairReadyEmailEnqueuer readyEmailEnqueuer;
    private final ReparacionCampos campos;
    private final ReparacionAssembler assembler;
    private final RepuestoService repuestoService;
    private final Clock clock;

    @Value("${garantia.dias-default:90}")
    private int garantiaDiasDefault;

    public ReparacionResponse actualizar(Long id, ReparacionRequest request) {
        Long tallerId = tenantService.currentTallerId();

        Reparacion reparacion = reparacionRepository.findByIdAndTallerIdForUpdate(id, tallerId)
                .orElseThrow(() -> reparacionNoEncontrada(id));

        EstadoReparacion previousState = reparacion.getEstado();
        // Una orden cerrada no se edita (solo admite cobros y reclamos en garantía).
        if (previousState.esCerrado()) {
            throw ordenCerrada(previousState);
        }
        campos.requireNoNewLegacyPhotos(request.fotos(), reparacion.getFotos());

        Equipo equipo = equipoService.obtenerEntidad(request.equipoId());

        User tecnico = request.hasTecnicoId()
                ? campos.resolverTecnico(request.tecnicoIdOrNull(), reparacion.getTecnico(), tallerId)
                : reparacion.getTecnico();

        // Las reglas del estado van antes que el chequeo de importes: sin cargo por revisión, el
        // error útil es PRECIO_FINAL_REQUERIDO y no un total proyectado sin sentido.
        if (request.estado() != null) {
            TransicionesEstado.validar(previousState, request.estado());
            requirePrecioFinalParaEntregar(previousState, request.estado(), request.precioFinal());
            requirePrecioFinalExplicitoParaCerrar(previousState, request.estado(), request.precioFinal());
        }

        BigDecimal manoDeObraPropuesta = request.precioFinal() != null
                ? request.precioFinal()
                : (request.precioEstimado() != null ? request.precioEstimado() : BigDecimal.ZERO);
        EstadoReparacion estadoDestino = request.estado() != null ? request.estado() : previousState;
        BigDecimal totalPropuesto = reparacion.calcularTotalEn(estadoDestino, manoDeObraPropuesta);
        EstadoCuentaOrden estadoActual = EstadoCuentaOrden.de(
                reparacion.calcularTotal(),
                cobroRepository.sumByReparacionId(reparacion.getId()));
        cobroInvariantPolicy.validarTotalProyectado(reparacion.getId(), estadoActual, totalPropuesto);

        reparacion.setEquipo(equipo);
        reparacion.setDescripcionProblema(request.descripcionProblema());
        // No pisamos el estado con null: si el request no trae estado, conservamos el actual
        // (la transición ya se validó arriba).
        if (request.estado() != null) {
            devolverStockSiSeCancela(reparacion, request.estado(), null);
            reparacion.setEstado(request.estado());
        }
        reparacion.setPrecioEstimado(request.precioEstimado());
        reparacion.setPrecioFinal(request.precioFinal());
        // La fecha de ingreso no se borra: si el request no la trae, se conserva la actual.
        if (request.fechaIngreso() != null) {
            reparacion.setFechaIngreso(request.fechaIngreso());
        }
        reparacion.setFechaEstimadaEntrega(request.fechaEstimadaEntrega());
        reparacion.setFechaEntrega(request.fechaEntrega());

        // Orden de trabajo ampliada
        campos.actualizarCredenciales(reparacion, request.patronDesbloqueo(), request.pinDesbloqueo(), true);
        reparacion.setAccesorios(request.accesorios());
        reparacion.setCondicionesIngreso(request.condicionesIngreso());
        reparacion.setObservaciones(request.observaciones());

        // Flags de riesgo del ingreso
        reparacion.setMojado(request.mojado());
        reparacion.setTrabajoEnPlaca(request.trabajoEnPlaca());
        reparacion.setNoTesteableAlIngreso(request.noTesteableAlIngreso());
        reparacion.setTieneBloqueoPantalla(request.tieneBloqueoPantalla());
        reparacion.setTieneCuentaVinculada(request.tieneCuentaVinculada() != null
                ? request.tieneCuentaVinculada() : CuentaVinculada.NINGUNA);
        reparacion.setClienteConoceCredenciales(request.clienteConoceCredenciales());

        reparacion.setTecnico(tecnico);
        if (request.fotos() != null) {
            if (reparacion.getFotos() == null) {
                reparacion.setFotos(new ArrayList<>());
            }
            reparacion.getFotos().clear();
            reparacion.getFotos().addAll(campos.mapFotos(request.fotos()));
        }

        // Garantía: el taller puede fijar días/condiciones antes de entregar.
        reparacion.setGarantiaDias(request.garantiaDias());
        reparacion.setGarantiaCondiciones(request.garantiaCondiciones());

        // Conformidad de entrega: explícita por request, o auto al quedar ENTREGADO.
        if (request.fechaConformidadEntrega() != null) {
            reparacion.setFechaConformidadEntrega(request.fechaConformidadEntrega());
        }
        procesarCierre(reparacion);

        Reparacion saved = reparacionRepository.save(reparacion);
        readyEmailEnqueuer.capture(saved, previousState);
        return assembler.responder(saved);
    }

    public ReparacionResponse cambiarEstado(
            Long id, EstadoReparacion nuevoEstado, BigDecimal precioFinal, List<Long> repuestosSinDevolver) {
        Reparacion reparacion = reparacionRepository.findByIdAndTallerIdForUpdate(id, tenantService.currentTallerId())
                .orElseThrow(() -> reparacionNoEncontrada(id));

        EstadoReparacion previousState = reparacion.getEstado();
        // El precio de este paso nunca modifica una orden cerrada (solo cobros y garantía la tocan).
        if (precioFinal != null && previousState.esCerrado()) {
            throw ordenCerrada(previousState);
        }
        TransicionesEstado.validar(reparacion.getEstado(), nuevoEstado);
        if (repuestosSinDevolver != null && !repuestosSinDevolver.isEmpty() && nuevoEstado != EstadoReparacion.CANCELADO) {
            throw new BadRequestException(
                    "REPUESTO_SIN_DEVOLVER_INVALIDO",
                    "Solo al cancelar la reparación podés indicar repuestos que no vuelven al stock.");
        }
        if (precioFinal != null) {
            // Misma regla que la edición completa: el nuevo total no puede quedar por debajo de lo cobrado.
            EstadoCuentaOrden estadoActual = EstadoCuentaOrden.de(
                    reparacion.calcularTotal(), cobroRepository.sumByReparacionId(reparacion.getId()));
            cobroInvariantPolicy.validarTotalProyectado(
                    reparacion.getId(), estadoActual,
                    reparacion.calcularTotalEn(nuevoEstado, precioFinal));
            reparacion.setPrecioFinal(precioFinal);
        }
        requirePrecioFinalParaEntregar(previousState, nuevoEstado, reparacion.getPrecioFinal());
        // Cancelar y abandonar exigen el precio explícito de este paso: uno guardado antes no alcanza.
        requirePrecioFinalExplicitoParaCerrar(previousState, nuevoEstado, precioFinal);
        devolverStockSiSeCancela(reparacion, nuevoEstado, repuestosSinDevolver);
        reparacion.setEstado(nuevoEstado);
        procesarCierre(reparacion);

        Reparacion saved = reparacionRepository.save(reparacion);
        readyEmailEnqueuer.capture(saved, previousState);
        return assembler.responder(saved);
    }

    public void eliminar(Long id) {
        Long tallerId = tenantService.currentTallerId();
        Reparacion reparacion = reparacionRepository.findByIdAndTallerIdForUpdate(id, tallerId)
                .orElseThrow(() -> reparacionNoEncontrada(id));

        // Solo se borran los errores de carga: una orden recién ingresada y sin historial.
        // Los cobros anulados cuentan: la anulación conserva el movimiento para auditoría.
        if (reparacion.getEstado() != EstadoReparacion.INGRESADO
                || reglas.conHistorial(List.of(id), tallerId).contains(id)) {
            throw new ConflictException(
                    "REPARACION_NO_ELIMINABLE",
                    "Solo se pueden eliminar órdenes recién ingresadas, sin cobros, presupuestos ni repuestos. "
                            + "Cancelala para que quede en el historial.");
        }

        reparacionRepository.delete(reparacion);
    }

    /**
     * Cancelling returns the stock of the order's inventory parts (decision D1), except the ids the client keeps
     * out. Runs after every validation, in the transaction of the state change, so a failed cancel returns nothing.
     */
    private void devolverStockSiSeCancela(
            Reparacion reparacion, EstadoReparacion destino, List<Long> sinDevolver) {
        if (destino == EstadoReparacion.CANCELADO && reparacion.getEstado() != EstadoReparacion.CANCELADO) {
            repuestoService.devolverStockPorCancelacion(reparacion.getId(), sinDevolver);
        }
    }

    /** Entregar exige precio final; 0 es válido (garantía, sin cargo). El saldo pendiente no bloquea. */
    private static void requirePrecioFinalParaEntregar(
            EstadoReparacion desde, EstadoReparacion hacia, BigDecimal precioFinal) {
        if (hacia == EstadoReparacion.ENTREGADO && desde != EstadoReparacion.ENTREGADO && precioFinal == null) {
            throw new ConflictException(
                    "PRECIO_FINAL_REQUERIDO",
                    "Para entregar la reparación cargá el precio final (puede ser 0).");
        }
    }

    /**
     * Cancelar y abandonar exigen un precio final explícito en el mismo pedido; 0 es válido.
     * Un precio guardado antes no alcanza: sin confirmarlo, el presupuesto estimado quedaría como deuda
     * de una orden cerrada que ya no se edita. Repetir el estado (X → X) no pide nada.
     */
    private static void requirePrecioFinalExplicitoParaCerrar(
            EstadoReparacion desde, EstadoReparacion hacia, BigDecimal precioFinal) {
        if (desde == hacia || precioFinal != null) {
            return;
        }
        String mensaje = switch (hacia) {
            case CANCELADO -> "Para cancelar la reparación indicá cuánto le cobrás por la revisión (puede ser 0).";
            case ABANDONADO -> "Para marcar la reparación como abandonada confirmá el precio final (puede ser 0).";
            default -> null;
        };
        if (mensaje != null) {
            throw new ConflictException("PRECIO_FINAL_REQUERIDO", mensaje);
        }
    }

    /**
     * Al cerrarse (ENTREGADA, CANCELADA o ABANDONADA) borra el PIN y el patrón: una orden cerrada ya no se edita,
     * así que después nadie podría borrarlos. Al quedar ENTREGADA, además, sella la conformidad (si falta) y fija
     * la garantía (inicio = hoy, fin = inicio + garantiaDias), una sola vez.
     */
    private void procesarCierre(Reparacion reparacion) {
        if (!reparacion.getEstado().esCerrado()) {
            return;
        }
        reparacion.setPatronDesbloqueoCifrado(null);
        reparacion.setPinDesbloqueoCifrado(null);
        reparacion.setCredencialesCifradoVersion((short) 1);
        if (reparacion.getEstado() != EstadoReparacion.ENTREGADO) {
            return;
        }
        if (reparacion.getFechaEntrega() == null) {
            reparacion.setFechaEntrega(campos.hoy());
        }
        if (reparacion.getFechaConformidadEntrega() == null) {
            reparacion.setFechaConformidadEntrega(LocalDateTime.now(clock));
        }
        if (reparacion.getGarantiaFin() == null) {
            int dias = reparacion.getGarantiaDias() != null ? reparacion.getGarantiaDias() : garantiaDiasDefault;
            LocalDate inicio = campos.hoy();
            reparacion.setGarantiaDias(dias);
            reparacion.setGarantiaInicio(inicio);
            reparacion.setGarantiaFin(inicio.plusDays(dias));
        }
    }
}
