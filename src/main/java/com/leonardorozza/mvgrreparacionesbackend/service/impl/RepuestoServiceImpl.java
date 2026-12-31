package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.security.RolActual;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Articulo;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanFeature;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoMovimientoStock;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Repuesto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.ArticuloRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.CobroRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.RepuestoRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.RepuestoService;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.repuesto.RepuestoRequestDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.repuesto.RepuestoResponseDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.finanzas.CobroInvariantPolicy;
import com.leonardorozza.mvgrreparacionesbackend.service.finanzas.EstadoCuentaOrden;
import com.leonardorozza.mvgrreparacionesbackend.utils.mapper.RepuestoMapper;
import com.leonardorozza.mvgrreparacionesbackend.service.precios.PreciosService;
import com.leonardorozza.mvgrreparacionesbackend.shared.Textos;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

@Service
@RequiredArgsConstructor
@Transactional
public class RepuestoServiceImpl implements RepuestoService {

    private final RepuestoRepository repuestoRepository;
    private final ReparacionRepository reparacionRepository;
    private final ArticuloRepository articuloRepository;
    private final CobroRepository cobroRepository;
    private final RepuestoMapper repuestoMapper;
    private final TenantService tenantService;
    private final CobroInvariantPolicy cobroInvariantPolicy;
    private final PlanFeatureService planFeatureService;
    private final MovimientoStockRecorder movimientoRecorder;
    private final PreciosService preciosService;

    // =====================================================
    // CREAR
    // =====================================================
    @Override
    public RepuestoResponseDTO crear(RepuestoRequestDTO request) {
        Long tallerId = tenantService.currentTallerId();
        int cantidad = cantidadDe(request);
        if (request.getArticuloId() != null) {
            planFeatureService.requerir(PlanFeature.INVENTARIO);
        }

        // Orden global de locks: reparaciones -> repuesto -> artículos.
        Reparacion reparacion = resolverReparacionForUpdate(request.getReparacionId(), tallerId);
        if (reparacion != null) {
            reparacion.getEstado().exigirAbierta();
            validarTotalProyectado(
                    reparacion,
                    reparacion.calcularTotal().add(contribucion(request.getPrecio(), cantidad)));
        }

        Articulo articulo = resolverArticuloForUpdate(request.getArticuloId(), tallerId);
        exigirActivo(articulo);
        ajustarStock(null, 0, null, articulo, cantidad, reparacion, TipoMovimientoStock.REPUESTO_AGREGADO);

        Repuesto repuesto = repuestoMapper.toEntity(request);
        repuesto.setReparacion(reparacion);
        repuesto.setArticulo(articulo);
        repuesto.setCantidad(cantidad);
        repuesto.setTaller(tenantService.currentTallerRef());
        repuesto.setCosto(costoAlVincular(request, articulo));

        return aDto(repuestoRepository.save(repuesto));
    }

    // =====================================================
    // ACTUALIZAR
    // =====================================================
    @Override
    public RepuestoResponseDTO actualizar(Long id, RepuestoRequestDTO request) {
        Long tallerId = tenantService.currentTallerId();
        RepuestoRepository.RepuestoVinculo vinculo = repuestoRepository
                .findVinculoByIdAndTallerId(id, tallerId)
                .orElseThrow(() -> repuestoNoEncontrado(id));

        Map<Long, Reparacion> reparaciones = bloquearReparaciones(
                vinculo.getReparacionId(), request.getReparacionId(), tallerId);
        // Ni sacar un repuesto de una orden cerrada ni asignarlo a una.
        reparaciones.values().forEach(r -> r.getEstado().exigirAbierta());

        Repuesto repuesto = repuestoRepository.findByIdAndTallerIdForUpdate(id, tallerId)
                .orElseThrow(() -> repuestoNoEncontrado(id));
        revalidarVinculo(vinculo, repuesto);

        int cantidadAnterior = cantidadLegacy(repuesto.getCantidad());
        int cantidadNueva = request.hasCantidad() ? cantidadDe(request) : cantidadAnterior;
        validarCambioDeTotal(repuesto, request, reparaciones, cantidadAnterior, cantidadNueva);

        Long articuloNuevoId = request.hasArticuloId() ? request.getArticuloId() : vinculo.getArticuloId();
        // Only an edit that moves inventory stock needs the feature: relinking or changing the quantity of a
        // linked part. Name/price edits, unlinking and free-text parts stay available on any plan.
        if (articuloNuevoId != null
                && (!Objects.equals(articuloNuevoId, vinculo.getArticuloId()) || cantidadNueva != cantidadAnterior)) {
            planFeatureService.requerir(PlanFeature.INVENTARIO);
        }
        Map<Long, Articulo> articulos = bloquearArticulos(
                vinculo.getArticuloId(), articuloNuevoId, tallerId);
        Articulo articuloAnterior = articulos.get(vinculo.getArticuloId());
        Articulo articuloNuevo = articulos.get(articuloNuevoId);
        // A part already on an archived article keeps working; only a new link is refused.
        if (!Objects.equals(articuloNuevoId, vinculo.getArticuloId())) {
            exigirActivo(articuloNuevo);
        }
        // Each side of the movement belongs to its own order: the stock left the old one and goes to the new one.
        ajustarStock(articuloAnterior, cantidadAnterior, reparaciones.get(vinculo.getReparacionId()),
                articuloNuevo, cantidadNueva, reparaciones.get(request.getReparacionId()),
                TipoMovimientoStock.REPUESTO_MODIFICADO);

        repuesto.setNombre(request.getNombre());
        repuesto.setDescripcion(request.getDescripcion());
        repuesto.setPrecio(request.getPrecio());
        repuesto.setCantidad(cantidadNueva);
        repuesto.setReparacion(reparaciones.get(request.getReparacionId()));
        repuesto.setArticulo(articuloNuevo);
        if (!Objects.equals(articuloNuevoId, vinculo.getArticuloId()) && articuloNuevo != null) {
            repuesto.setCosto(costoAlVincular(request, articuloNuevo));
        } else if (RolActual.esAdmin() && request.hasCosto()) {
            repuesto.setCosto(request.getCosto());
        } // otherwise the stored cost stays: quantity edits, unlinking and any employee edit

        return aDto(repuestoRepository.save(repuesto));
    }

    // =====================================================
    // OBTENER POR ID
    // =====================================================
    @Override
    @Transactional(readOnly = true)
    public RepuestoResponseDTO obtenerPorId(Long id) {
        return repuestoRepository.findByIdAndTallerId(id, tenantService.currentTallerId())
                .map(this::aDto)
                .orElseThrow(() -> repuestoNoEncontrado(id));
    }

    // =====================================================
    // LISTAR TODOS
    // =====================================================
    @Override
    @Transactional(readOnly = true)
    public Page<RepuestoResponseDTO> listar(String q, Pageable pageable) {
        return repuestoRepository.search(tenantService.currentTallerId(), Textos.limpiarEspacios(q), pageable)
                .map(this::aDto);
    }

    // =====================================================
    // LISTAR POR REPARACION
    // =====================================================
    @Override
    @Transactional(readOnly = true)
    public List<RepuestoResponseDTO> listarPorReparacion(Long reparacionId) {
        Long tallerId = tenantService.currentTallerId();

        if (!reparacionRepository.existsByIdAndTallerId(reparacionId, tallerId)) {
            throw new ResourceNotFoundException("Reparación no encontrada con ID: " + reparacionId);
        }

        return repuestoRepository.findByReparacionIdAndTallerId(reparacionId, tallerId)
                .stream()
                .map(this::aDto)
                .toList();
    }

    // =====================================================
    // COSTO (solo ADMIN, la reparación puede estar cerrada)
    // =====================================================
    @Override
    public RepuestoResponseDTO actualizarCosto(Long id, BigDecimal costo) {
        Long tallerId = tenantService.currentTallerId();
        // The part is the last lock in the global order and nothing else is touched, so no other lock is needed:
        // the cost changes neither the total, the stock nor the movements, and closed repairs are allowed.
        Repuesto repuesto = repuestoRepository.findByIdAndTallerIdForUpdate(id, tallerId)
                .orElseThrow(() -> repuestoNoEncontrado(id));
        repuesto.setCosto(costo);
        return aDto(repuestoRepository.save(repuesto));
    }

    // =====================================================
    // ELIMINAR
    // =====================================================
    @Override
    public void eliminar(Long id) {
        Long tallerId = tenantService.currentTallerId();
        RepuestoRepository.RepuestoVinculo vinculo = repuestoRepository
                .findVinculoByIdAndTallerId(id, tallerId)
                .orElseThrow(() -> repuestoNoEncontrado(id));

        Reparacion reparacion = resolverReparacionForUpdate(vinculo.getReparacionId(), tallerId);
        if (reparacion != null) {
            reparacion.getEstado().exigirAbierta();
        }
        Repuesto repuesto = repuestoRepository.findByIdAndTallerIdForUpdate(id, tallerId)
                .orElseThrow(() -> repuestoNoEncontrado(id));
        revalidarVinculo(vinculo, repuesto);

        int cantidad = cantidadLegacy(repuesto.getCantidad());
        if (reparacion != null) {
            validarTotalProyectado(
                    reparacion,
                    reparacion.calcularTotal().subtract(contribucion(repuesto.getPrecio(), cantidad)));
        }

        Articulo articulo = resolverArticuloForUpdate(vinculo.getArticuloId(), tallerId);
        ajustarStock(articulo, cantidad, reparacion, null, 0, null, TipoMovimientoStock.REPUESTO_QUITADO);
        if (reparacion != null) {
            // Reparacion.repuestos cascades ALL: a part still in the loaded collection would be re-persisted on flush.
            reparacion.getRepuestos().remove(repuesto);
        }
        repuestoRepository.delete(repuesto);
    }

    // =====================================================
    // DEVOLVER STOCK AL CANCELAR LA ORDEN
    // =====================================================
    @Override
    public void devolverStockPorCancelacion(Long reparacionId, Collection<Long> sinDevolver) {
        Long tallerId = tenantService.currentTallerId();
        // The caller already holds the order lock; lock order stays reparaciones -> repuestos -> artículos by id.
        List<Repuesto> repuestos = repuestoRepository
                .findByReparacionIdAndTallerIdForUpdateOrderByIdAsc(reparacionId, tallerId);
        Set<Long> excluidos = new TreeSet<>();
        if (sinDevolver != null) {
            sinDevolver.stream().filter(Objects::nonNull).forEach(excluidos::add);
        }

        Set<Long> delInventario = new TreeSet<>();
        Map<Long, List<Repuesto>> aDevolver = new TreeMap<>();
        for (Repuesto repuesto : repuestos) {
            if (repuesto.getArticulo() == null) {
                continue;
            }
            delInventario.add(repuesto.getId());
            if (!excluidos.contains(repuesto.getId()) && !repuesto.isStockDevuelto()) {
                aDevolver.computeIfAbsent(repuesto.getArticulo().getId(), k -> new ArrayList<>())
                        .add(repuesto);
            }
        }
        if (!delInventario.containsAll(excluidos)) {
            throw new BadRequestException(
                    "REPUESTO_SIN_DEVOLVER_INVALIDO",
                    "Los repuestos a dejar sin devolver deben ser repuestos de esta reparación que salieron del inventario.");
        }

        for (Map.Entry<Long, List<Repuesto>> entry : aDevolver.entrySet()) {
            Articulo articulo = resolverArticuloForUpdate(entry.getKey(), tallerId);
            for (Repuesto repuesto : entry.getValue()) {
                int cantidad = cantidadLegacy(repuesto.getCantidad());
                articulo.setStock(stockSeguro((long) articulo.getStock() + cantidad));
                repuesto.setStockDevuelto(true);
                movimientoRecorder.registrar(
                        articulo, TipoMovimientoStock.DEVUELTO_AL_CANCELAR, cantidad, null, repuesto.getReparacion());
            }
            articuloRepository.save(articulo);
            repuestoRepository.saveAll(entry.getValue());
        }
    }

    /** Cost of a part being linked to an article: the ADMIN's explicit value, else the article's current cost. */
    private BigDecimal costoAlVincular(RepuestoRequestDTO request, Articulo articulo) {
        BigDecimal delAdmin = RolActual.esAdmin() ? request.getCosto() : null;
        if (delAdmin != null) {
            return delAdmin;
        }
        if (articulo == null || articulo.getCosto() != null || articulo.getCostoUsd() == null) {
            return articulo == null ? null : articulo.getCosto();
        }
        // Priced in dollars: the part keeps the pesos of today's rate, a snapshot a later rate never touches.
        return preciosService.contexto(tenantService.currentTallerId()).costoEnPesos(articulo);
    }

    /** The only place that fills the cost of the response: employees never receive it. */
    private RepuestoResponseDTO aDto(Repuesto repuesto) {
        RepuestoResponseDTO dto = repuestoMapper.toDTO(repuesto);
        dto.setCosto(RolActual.esAdmin() ? repuesto.getCosto() : null);
        return dto;
    }

    private Map<Long, Reparacion> bloquearReparaciones(
            Long primerId, Long segundoId, Long tallerId) {
        TreeSet<Long> ids = idsOrdenados(primerId, segundoId);
        Map<Long, Reparacion> resultado = new LinkedHashMap<>();
        for (Long reparacionId : ids) {
            resultado.put(reparacionId, reparacionRepository
                    .findByIdAndTallerIdForUpdate(reparacionId, tallerId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Reparación no encontrada con ID: " + reparacionId)));
        }
        return resultado;
    }

    private Map<Long, Articulo> bloquearArticulos(
            Long primerId, Long segundoId, Long tallerId) {
        TreeSet<Long> ids = idsOrdenados(primerId, segundoId);
        Map<Long, Articulo> resultado = new LinkedHashMap<>();
        for (Long articuloId : ids) {
            resultado.put(articuloId, articuloRepository
                    .findByIdAndTallerIdForUpdate(articuloId, tallerId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Artículo no encontrado con ID: " + articuloId)));
        }
        return resultado;
    }

    private TreeSet<Long> idsOrdenados(Long primerId, Long segundoId) {
        TreeSet<Long> ids = new TreeSet<>();
        if (primerId != null) {
            ids.add(primerId);
        }
        if (segundoId != null) {
            ids.add(segundoId);
        }
        return ids;
    }

    private void validarCambioDeTotal(
            Repuesto repuesto,
            RepuestoRequestDTO request,
            Map<Long, Reparacion> reparaciones,
            int cantidadAnterior,
            int cantidadNueva) {
        Long reparacionAnteriorId = idDe(repuesto.getReparacion());
        Long reparacionNuevaId = request.getReparacionId();
        BigDecimal aporteAnterior = contribucion(repuesto.getPrecio(), cantidadAnterior);
        BigDecimal aporteNuevo = contribucion(request.getPrecio(), cantidadNueva);

        if (Objects.equals(reparacionAnteriorId, reparacionNuevaId)) {
            Reparacion reparacion = reparaciones.get(reparacionAnteriorId);
            if (reparacion != null) {
                validarTotalProyectado(
                        reparacion,
                        reparacion.calcularTotal().subtract(aporteAnterior).add(aporteNuevo));
            }
            return;
        }

        Reparacion anterior = reparaciones.get(reparacionAnteriorId);
        if (anterior != null) {
            validarTotalProyectado(anterior, anterior.calcularTotal().subtract(aporteAnterior));
        }

        Reparacion nueva = reparaciones.get(reparacionNuevaId);
        if (nueva != null) {
            validarTotalProyectado(nueva, nueva.calcularTotal().add(aporteNuevo));
        }
    }

    private void validarTotalProyectado(Reparacion reparacion, BigDecimal totalProyectado) {
        EstadoCuentaOrden estadoActual = EstadoCuentaOrden.de(
                reparacion.calcularTotal(),
                cobroRepository.sumByReparacionId(reparacion.getId()));
        cobroInvariantPolicy.validarTotalProyectado(
                reparacion.getId(), estadoActual, totalProyectado);
    }

    private void ajustarStock(
            Articulo articuloAnterior,
            int cantidadAnterior,
            Reparacion reparacionAnterior,
            Articulo articuloNuevo,
            int cantidadNueva,
            Reparacion reparacionNueva,
            TipoMovimientoStock tipo) {
        if (articuloAnterior == null && articuloNuevo == null) {
            return;
        }

        if (articuloAnterior != null && articuloNuevo != null
                && Objects.equals(articuloAnterior.getId(), articuloNuevo.getId())) {
            long stockDisponible = (long) articuloAnterior.getStock() + cantidadAnterior;
            long stockProyectado = stockDisponible - cantidadNueva;
            validarStockDisponible(
                    articuloAnterior, stockProyectado, stockDisponible, cantidadNueva);
            if (Objects.equals(idDe(reparacionAnterior), idDe(reparacionNueva))) {
                articuloAnterior.setStock(stockSeguro(stockProyectado));
                articuloRepository.save(articuloAnterior);
                movimientoRecorder.registrar(
                        articuloAnterior, tipo, cantidadAnterior - cantidadNueva, null, reparacionNueva);
                return;
            }
            // The part moved to another order: two rows so each order's history is accurate, even if they net out.
            articuloAnterior.setStock(stockSeguro(stockDisponible));
            movimientoRecorder.registrar(articuloAnterior, tipo, cantidadAnterior, null, reparacionAnterior);
            articuloAnterior.setStock(stockSeguro(stockProyectado));
            articuloRepository.save(articuloAnterior);
            movimientoRecorder.registrar(articuloAnterior, tipo, -cantidadNueva, null, reparacionNueva);
            return;
        }

        long stockNuevo = articuloNuevo == null
                ? 0L
                : (long) articuloNuevo.getStock() - cantidadNueva;
        if (articuloNuevo != null) {
            validarStockDisponible(
                    articuloNuevo, stockNuevo, articuloNuevo.getStock(), cantidadNueva);
        }

        if (articuloAnterior != null) {
            articuloAnterior.setStock(stockSeguro((long) articuloAnterior.getStock() + cantidadAnterior));
            articuloRepository.save(articuloAnterior);
            movimientoRecorder.registrar(articuloAnterior, tipo, cantidadAnterior, null, reparacionAnterior);
        }
        if (articuloNuevo != null) {
            articuloNuevo.setStock(stockSeguro(stockNuevo));
            articuloRepository.save(articuloNuevo);
            movimientoRecorder.registrar(articuloNuevo, tipo, -cantidadNueva, null, reparacionNueva);
        }
    }

    private void validarStockDisponible(
            Articulo articulo,
            long stockProyectado,
            long stockDisponible,
            int cantidadPedida) {
        if (stockProyectado >= 0) {
            return;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("articuloId", articulo.getId());
        details.put("stock", stockDisponible);
        details.put("cantidad", cantidadPedida);
        throw new BadRequestException(
                "STOCK_INSUFICIENTE",
                "Stock insuficiente de '" + articulo.getNombre()
                        + "' (disponible: " + stockDisponible
                        + ", pedido: " + cantidadPedida + ").",
                details);
    }

    private int stockSeguro(long value) {
        if (value > Integer.MAX_VALUE) {
            throw new BadRequestException("El stock resultante excede el máximo permitido.");
        }
        return (int) value;
    }

    private int cantidadDe(RepuestoRequestDTO request) {
        Integer cantidad = request.getCantidad();
        if (cantidad == null) {
            return 1;
        }
        if (cantidad <= 0) {
            throw new BadRequestException("La cantidad debe ser mayor que cero.");
        }
        return cantidad;
    }

    private int cantidadLegacy(int cantidad) {
        return Math.max(1, cantidad);
    }

    private BigDecimal contribucion(BigDecimal precio, int cantidad) {
        BigDecimal precioSeguro = precio == null ? BigDecimal.ZERO : precio;
        return precioSeguro.multiply(BigDecimal.valueOf(cantidadLegacy(cantidad)));
    }

    private Reparacion resolverReparacionForUpdate(Long reparacionId, Long tallerId) {
        if (reparacionId == null) {
            return null;
        }
        return reparacionRepository.findByIdAndTallerIdForUpdate(reparacionId, tallerId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Reparación no encontrada con ID: " + reparacionId));
    }

    private void exigirActivo(Articulo articulo) {
        if (articulo != null && !articulo.isActivo()) {
            throw new ConflictException(
                    "ARTICULO_ARCHIVADO",
                    "El artículo está archivado. Reactivalo para usarlo en una reparación.");
        }
    }

    private Articulo resolverArticuloForUpdate(Long articuloId, Long tallerId) {
        if (articuloId == null) {
            return null;
        }
        return articuloRepository.findByIdAndTallerIdForUpdate(articuloId, tallerId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Artículo no encontrado con ID: " + articuloId));
    }

    private void revalidarVinculo(
            RepuestoRepository.RepuestoVinculo esperado, Repuesto actual) {
        if (Objects.equals(esperado.getReparacionId(), idDe(actual.getReparacion()))
                && Objects.equals(esperado.getArticuloId(), idDe(actual.getArticulo()))) {
            return;
        }
        throw new ConflictException(
                "REPUESTO_CAMBIO_CONCURRENTE",
                "El repuesto cambió mientras se procesaba la operación. Reintentá.");
    }

    private Long idDe(Reparacion reparacion) {
        return reparacion == null ? null : reparacion.getId();
    }

    private Long idDe(Articulo articulo) {
        return articulo == null ? null : articulo.getId();
    }

    private ResourceNotFoundException repuestoNoEncontrado(Long id) {
        return new ResourceNotFoundException("Repuesto no encontrado con ID: " + id);
    }
}
