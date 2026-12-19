package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.security.RolActual;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Articulo;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanFeature;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoMovimientoStock;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.ArticuloRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.MovimientoStockRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.RepuestoRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario.AjusteStockRequestDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario.ArticuloRequestDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario.ArticuloResponseDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario.MovimientoStockResponseDTO;
import com.leonardorozza.mvgrreparacionesbackend.shared.TextoBusqueda;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional
@Slf4j
public class ArticuloService {

    private final ArticuloRepository articuloRepository;
    private final RepuestoRepository repuestoRepository;
    private final TenantService tenantService;
    private final PlanFeatureService planFeatureService;
    private final MovimientoStockRecorder movimientoRecorder;
    private final MovimientoStockRepository movimientoRepository;

    public ArticuloResponseDTO crear(ArticuloRequestDTO request) {
        planFeatureService.requerir(PlanFeature.INVENTARIO);
        Articulo articulo = Articulo.builder()
                .taller(tenantService.currentTallerRef())
                .nombre(request.getNombre())
                .descripcion(request.getDescripcion())
                .sku(request.getSku())
                .precio(request.getPrecio() != null ? request.getPrecio() : BigDecimal.ZERO)
                .costo(RolActual.esAdmin() ? request.getCosto() : null)
                .stock(request.getStock() != null ? request.getStock() : 0)
                .stockMinimo(request.getStockMinimo() != null ? request.getStockMinimo() : 0)
                .activo(true)
                .build();
        Articulo guardado = articuloRepository.save(articulo);
        movimientoRecorder.registrar(guardado, TipoMovimientoStock.STOCK_INICIAL, guardado.getStock(), null, null);
        return toDTO(guardado, false);
    }

    public ArticuloResponseDTO actualizar(Long id, ArticuloRequestDTO request) {
        planFeatureService.requerir(PlanFeature.INVENTARIO);
        Articulo a = obtenerEntidadForUpdate(id);
        a.setNombre(request.getNombre());
        a.setDescripcion(request.getDescripcion());
        a.setSku(request.getSku());
        a.setPrecio(request.getPrecio() != null ? request.getPrecio() : BigDecimal.ZERO);
        // An employee never receives the cost, so their edit cannot say anything about it: keep the stored one.
        if (RolActual.esAdmin()) {
            a.setCosto(request.getCosto());
        }
        // PUT replaces the whole article: a cleared minimum means "no minimum" (0), not "keep the old one".
        a.setStockMinimo(request.getStockMinimo() != null ? request.getStockMinimo() : 0);
        // El stock NO se cambia acá: se ajusta con /ajuste para dejar trazabilidad.
        return toDTO(articuloRepository.save(a), enUso(a.getId()));
    }

    @Transactional(readOnly = true)
    public ArticuloResponseDTO obtener(Long id) {
        Articulo a = obtenerEntidad(id);
        return toDTO(a, enUso(a.getId()));
    }

    @Transactional(readOnly = true)
    public Page<ArticuloResponseDTO> listar(String q, boolean archivados, Pageable pageable) {
        Long tallerId = tenantService.currentTallerId();
        Page<Articulo> page = articuloRepository.search(tallerId, !archivados, TextoBusqueda.patron(q), pageable);
        Set<Long> enUso = idsEnUso(page.getContent(), tallerId);
        return page.map(a -> toDTO(a, enUso.contains(a.getId())));
    }

    @Transactional(readOnly = true)
    public List<ArticuloResponseDTO> stockBajo() {
        Long tallerId = tenantService.currentTallerId();
        List<Articulo> articulos = articuloRepository.findStockBajo(tallerId);
        Set<Long> enUso = idsEnUso(articulos, tallerId);
        return articulos.stream().map(a -> toDTO(a, enUso.contains(a.getId()))).toList();
    }

    public ArticuloResponseDTO ajustarStock(Long id, AjusteStockRequestDTO request) {
        planFeatureService.requerir(PlanFeature.INVENTARIO);
        Articulo a = obtenerEntidadForUpdate(id);
        long nuevo = (long) a.getStock() + request.getDelta();
        if (nuevo < 0) {
            throw new BadRequestException("El ajuste deja el stock en negativo (stock actual: " + a.getStock() + ").");
        }
        if (nuevo > Integer.MAX_VALUE) {
            throw new BadRequestException("El ajuste excede el stock máximo permitido.");
        }
        a.setStock((int) nuevo);
        movimientoRecorder.registrar(a, TipoMovimientoStock.AJUSTE, request.getDelta(), request.getMotivo(), null);
        log.info("Ajuste de stock articulo {}: delta={} -> {} ({})", id, request.getDelta(), nuevo, request.getMotivo());
        return toDTO(articuloRepository.save(a), enUso(a.getId()));
    }

    public ArticuloResponseDTO cambiarArchivo(Long id, boolean activo) {
        planFeatureService.requerir(PlanFeature.INVENTARIO);
        Articulo a = obtenerEntidadForUpdate(id);
        if (a.isActivo() != activo) {
            a.setActivo(activo);
            a = articuloRepository.save(a);
        }
        return toDTO(a, enUso(a.getId()));
    }

    @Transactional(readOnly = true)
    public Page<MovimientoStockResponseDTO> movimientos(Long id, Pageable pageable) {
        Articulo a = obtenerEntidad(id);
        // The query fixes the order (newest first); ignore any client sort.
        return movimientoRepository.historial(
                tenantService.currentTallerId(), a.getId(), PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
    }

    public void eliminar(Long id) {
        planFeatureService.requerir(PlanFeature.INVENTARIO);
        Long tallerId = tenantService.currentTallerId();
        Articulo a = obtenerEntidadForUpdate(id);
        if (repuestoRepository.existsByArticuloIdAndTallerId(id, tallerId)) {
            throw new ConflictException(
                    "ARTICULO_EN_USO",
                    "No podés borrar un artículo usado por repuestos registrados.");
        }
        articuloRepository.delete(a);
    }

    private Articulo obtenerEntidad(Long id) {
        return articuloRepository.findByIdAndTallerId(id, tenantService.currentTallerId())
                .orElseThrow(() -> new ResourceNotFoundException("Artículo no encontrado con ID: " + id));
    }

    private Articulo obtenerEntidadForUpdate(Long id) {
        return articuloRepository.findByIdAndTallerIdForUpdate(id, tenantService.currentTallerId())
                .orElseThrow(() -> new ResourceNotFoundException("Artículo no encontrado con ID: " + id));
    }

    private boolean enUso(Long articuloId) {
        return repuestoRepository.existsByArticuloIdAndTallerId(articuloId, tenantService.currentTallerId());
    }

    private Set<Long> idsEnUso(List<Articulo> articulos, Long tallerId) {
        if (articulos.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(repuestoRepository.idsArticulosEnUso(
                articulos.stream().map(Articulo::getId).toList(), tallerId));
    }

    private ArticuloResponseDTO toDTO(Articulo a, boolean enUso) {
        return new ArticuloResponseDTO(
                a.getId(), a.getNombre(), a.getDescripcion(), a.getSku(),
                a.getPrecio(), RolActual.esAdmin() ? a.getCosto() : null, a.getStock(), a.getStockMinimo(),
                a.isActivo(), a.getStockMinimo() > 0 && a.getStock() <= a.getStockMinimo(), enUso);
    }
}
