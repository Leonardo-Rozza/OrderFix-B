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
import com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario.AsignarCategoriaRequest;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario.CategoriaArticulosDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario.MovimientoStockResponseDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.precios.PrecioSugerido;
import com.leonardorozza.mvgrreparacionesbackend.service.precios.PreciosContexto;
import com.leonardorozza.mvgrreparacionesbackend.service.precios.PreciosService;
import com.leonardorozza.mvgrreparacionesbackend.shared.TextoBusqueda;
import com.leonardorozza.mvgrreparacionesbackend.ventas.persistence.VentaItemRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Comparator;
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
    private final VentaItemRepository ventaItemRepository;
    private final TenantService tenantService;
    private final PlanFeatureService planFeatureService;
    private final MovimientoStockRecorder movimientoRecorder;
    private final MovimientoStockRepository movimientoRepository;
    private final PreciosService preciosService;

    public ArticuloResponseDTO crear(ArticuloRequestDTO request) {
        planFeatureService.requerir(PlanFeature.INVENTARIO);
        boolean admin = RolActual.esAdmin();
        if (admin) {
            exigirUnaSolaMoneda(request.getCosto(), request.getCostoUsd());
        }
        Articulo articulo = Articulo.builder()
                .taller(tenantService.currentTallerRef())
                .nombre(request.getNombre())
                .descripcion(request.getDescripcion())
                .sku(request.getSku())
                .categoria(unificarCategoria(request.getCategoria(), List.of()))
                .precio(request.getPrecio() != null ? request.getPrecio() : BigDecimal.ZERO)
                .costo(admin ? request.getCosto() : null)
                .costoUsd(admin ? request.getCostoUsd() : null)
                .stock(request.getStock() != null ? request.getStock() : 0)
                .stockMinimo(request.getStockMinimo() != null ? request.getStockMinimo() : 0)
                .activo(true)
                .build();
        Articulo guardado = articuloRepository.save(articulo);
        movimientoRecorder.registrar(guardado, TipoMovimientoStock.STOCK_INICIAL, guardado.getStock(), null, null);
        return toDTO(guardado, false, contexto());
    }

    public ArticuloResponseDTO actualizar(Long id, ArticuloRequestDTO request) {
        planFeatureService.requerir(PlanFeature.INVENTARIO);
        Articulo a = obtenerEntidadForUpdate(id);
        exigirPrecioDelTitular(a, request.getPrecio());
        a.setNombre(request.getNombre());
        a.setDescripcion(request.getDescripcion());
        a.setSku(request.getSku());
        if (request.hasCategoria()) {
            a.setCategoria(unificarCategoria(request.getCategoria(), List.of(id)));
        }
        a.setPrecio(request.getPrecio() != null ? request.getPrecio() : BigDecimal.ZERO);
        // An employee never receives the cost, so their edit cannot say anything about it: keep the stored one.
        if (RolActual.esAdmin()) {
            actualizarCosto(a, request);
        }
        // PUT replaces the whole article: a cleared minimum means "no minimum" (0), not "keep the old one".
        a.setStockMinimo(request.getStockMinimo() != null ? request.getStockMinimo() : 0);
        // El stock NO se cambia acá: se ajusta con /ajuste para dejar trazabilidad.
        return toDTO(articuloRepository.save(a), enUso(a.getId()), contexto());
    }

    /** Said instead of ignored: whoever typed the new price has to know that it was not stored. */
    private static void exigirPrecioDelTitular(Articulo a, BigDecimal precio) {
        if (!RolActual.esAdmin() && precio != null && precio.compareTo(a.getPrecio()) != 0) {
            throw new BadRequestException("PRECIO_SOLO_TITULAR",
                    "Solo el titular del taller puede cambiar el precio de venta. Cerrá el artículo y volvé a abrirlo.");
        }
    }

    /**
     * An article is priced in pesos or in dollars, never both. A dollar cost clears the peso one and the other way
     * around; with no {@code costoUsd} in the request an article priced in dollars keeps it (a page loaded before
     * this release does not know the field and sends back the pesos it read).
     */
    private void actualizarCosto(Articulo a, ArticuloRequestDTO request) {
        exigirUnaSolaMoneda(request.getCosto(), request.getCostoUsd());
        if (request.getCostoUsd() != null) {
            a.setCostoUsd(request.getCostoUsd());
            a.setCosto(null);
        } else if (request.hasCostoUsd() || a.getCostoUsd() == null) {
            a.setCostoUsd(null);
            a.setCosto(request.getCosto());
        }
    }

    /** What was paid replaces the cost: the next sales have to be compared with the price of today. */
    private void actualizarCostoDeEntrada(Articulo a, AjusteStockRequestDTO request) {
        if (request.getCosto() == null && request.getCostoUsd() == null) {
            return;
        }
        exigirUnaSolaMoneda(request.getCosto(), request.getCostoUsd());
        if (request.getDelta() < 0) {
            throw new BadRequestException("El costo se carga cuando entra stock, no cuando sale.");
        }
        a.setCosto(request.getCosto());
        a.setCostoUsd(request.getCostoUsd());
        BigDecimal sugerido = request.isCambiarPrecio() ? preciosService.contexto().precioSugerido(a) : null;
        if (PrecioSugerido.sube(a.getPrecio(), sugerido)) {
            a.setPrecio(sugerido);
        }
    }

    private static void exigirUnaSolaMoneda(BigDecimal costo, BigDecimal costoUsd) {
        if (costo != null && costoUsd != null) {
            throw new BadRequestException("Cargá el costo en pesos o en dólares, no los dos.");
        }
    }

    @Transactional(readOnly = true)
    public ArticuloResponseDTO obtener(Long id) {
        Articulo a = obtenerEntidad(id);
        return toDTO(a, enUso(a.getId()), contexto());
    }

    @Transactional(readOnly = true)
    public Page<ArticuloResponseDTO> listar(String q, boolean archivados, boolean sinCategoria, Pageable pageable) {
        Long tallerId = tenantService.currentTallerId();
        Page<Articulo> page = articuloRepository.search(
                tallerId, !archivados, sinCategoria, TextoBusqueda.patron(q), pageable);
        Set<Long> enUso = idsEnUso(page.getContent(), tallerId);
        PreciosContexto precios = contexto(); // once for the whole page
        return page.map(a -> toDTO(a, enUso.contains(a.getId()), precios));
    }

    @Transactional(readOnly = true)
    public List<ArticuloResponseDTO> stockBajo() {
        Long tallerId = tenantService.currentTallerId();
        List<Articulo> articulos = articuloRepository.findStockBajo(tallerId);
        Set<Long> enUso = idsEnUso(articulos, tallerId);
        PreciosContexto precios = contexto();
        return articulos.stream().map(a -> toDTO(a, enUso.contains(a.getId()), precios)).toList();
    }

    /** Active articles whose sale price is under 95 % of the suggested one, the furthest behind first. */
    @Transactional(readOnly = true)
    public List<ArticuloResponseDTO> preciosAtrasados(String q) {
        Long tallerId = tenantService.currentTallerId();
        PreciosContexto precios = preciosService.contexto(tallerId);
        if (precios.recargo() == null) {
            return List.of(); // no markup, no suggestion, nothing to compare with
        }
        BigDecimal factor = BigDecimal.ONE.add(precios.recargo().divide(BigDecimal.valueOf(100)));
        List<Articulo> candidatos = articuloRepository.findPosiblesPreciosAtrasados(
                tallerId, precios.tasa() == null ? BigDecimal.ZERO : precios.tasa(),
                factor.multiply(new BigDecimal("0.95")), new BigDecimal("95"), TextoBusqueda.patron(q));
        List<Articulo> atrasados = candidatos.stream().filter(precios::precioAtrasado)
                .sorted(Comparator
                        .comparing((Articulo a) -> a.getPrecio().divide(precios.precioSugerido(a), 6, RoundingMode.HALF_UP))
                        .thenComparing(Articulo::getNombre).thenComparing(Articulo::getId))
                .toList();
        Set<Long> enUso = idsEnUso(atrasados, tallerId);
        return atrasados.stream().map(a -> toDTO(a, enUso.contains(a.getId()), precios)).toList();
    }

    public ArticuloResponseDTO ajustarStock(Long id, AjusteStockRequestDTO request) {
        planFeatureService.requerir(PlanFeature.INVENTARIO);
        Articulo a = obtenerEntidadForUpdate(id);
        long nuevo = (long) a.getStock() + request.getDelta();
        if (nuevo < 0) {
            throw new BadRequestException("El ajuste deja el stock en negativo (stock actual: " + a.getStock() + ").");
        }
        if (request.getDelta() > 0 && nuevo > ArticuloRequestDTO.STOCK_MAXIMO) {
            throw new BadRequestException("Un artículo puede tener hasta 1.000.000 de unidades (stock actual: " + a.getStock() + ").");
        }
        if (nuevo > Integer.MAX_VALUE) {
            throw new BadRequestException("El ajuste excede el stock máximo permitido.");
        }
        if (RolActual.esAdmin()) {
            actualizarCostoDeEntrada(a, request);
        }
        a.setStock((int) nuevo);
        movimientoRecorder.registrar(a, TipoMovimientoStock.AJUSTE, request.getDelta(), request.getMotivo(), null);
        log.info("Ajuste de stock articulo {}: delta={} -> {}", id, request.getDelta(), nuevo);
        return toDTO(articuloRepository.save(a), enUso(a.getId()), contexto());
    }

    @Transactional(readOnly = true)
    public List<CategoriaArticulosDTO> categorias() {
        return articuloRepository.categorias(tenantService.currentTallerId());
    }

    /** Articles of another workshop, or already deleted, are left out of the count. */
    public AsignarCategoriaRequest.Resultado asignarCategoria(AsignarCategoriaRequest request) {
        planFeatureService.requerir(PlanFeature.INVENTARIO);
        String categoria = unificarCategoria(request.categoria(), request.articuloIds());
        int actualizados = articuloRepository.asignarCategoria(
                tenantService.currentTallerId(), request.articuloIds(), categoria, LocalDateTime.now());
        return new AsignarCategoriaRequest.Resultado(actualizados, categoria);
    }

    /** "baterias" takes the spelling "Baterías" when another article already has it, so the report does not split it. */
    private String unificarCategoria(String categoria, Collection<Long> articulosEditados) {
        if (categoria == null) {
            return null;
        }
        String buscada = TextoBusqueda.normalizar(categoria);
        return articuloRepository.categoriasDeOtros(tenantService.currentTallerId(),
                        articulosEditados.isEmpty() ? List.of(-1L) : articulosEditados).stream()
                .filter(existente -> TextoBusqueda.normalizar(existente).equals(buscada))
                .findFirst().orElse(categoria);
    }

    public ArticuloResponseDTO cambiarArchivo(Long id, boolean activo) {
        planFeatureService.requerir(PlanFeature.INVENTARIO);
        Articulo a = obtenerEntidadForUpdate(id);
        if (a.isActivo() != activo) {
            a.setActivo(activo);
            a = articuloRepository.save(a);
        }
        return toDTO(a, enUso(a.getId()), contexto());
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
        Articulo a = obtenerEntidadForUpdate(id);
        if (enUso(id)) {
            throw new ConflictException(
                    "ARTICULO_EN_USO",
                    "No podés borrar un artículo usado en reparaciones o ventas. Podés archivarlo.");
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
        Long tallerId = tenantService.currentTallerId();
        return repuestoRepository.existsByArticuloIdAndTallerId(articuloId, tallerId)
                || ventaItemRepository.existsByArticuloIdAndTallerId(articuloId, tallerId);
    }

    private Set<Long> idsEnUso(List<Articulo> articulos, Long tallerId) {
        if (articulos.isEmpty()) {
            return Set.of();
        }
        List<Long> ids = articulos.stream().map(Articulo::getId).toList();
        Set<Long> enUso = new HashSet<>(repuestoRepository.idsArticulosEnUso(ids, tallerId));
        enUso.addAll(ventaItemRepository.idsArticulosVendidos(ids, tallerId));
        return enUso;
    }

    /** The rate and markup, read once per request; employees never see prices of cost, so they never load it. */
    private PreciosContexto contexto() {
        return RolActual.esAdmin() ? preciosService.contexto() : null;
    }

    /** @param precios null for an employee: cost, dollar cost, suggestion and "behind" are never sent to them */
    private ArticuloResponseDTO toDTO(Articulo a, boolean enUso, PreciosContexto precios) {
        boolean admin = precios != null && RolActual.esAdmin();
        return new ArticuloResponseDTO(
                a.getId(), a.getNombre(), a.getDescripcion(), a.getSku(),
                a.getPrecio(), admin ? precios.costoEnPesos(a) : null, a.getStock(), a.getStockMinimo(),
                a.isActivo(), a.getStockMinimo() > 0 && a.getStock() <= a.getStockMinimo(), enUso,
                admin ? a.getCostoUsd() : null, admin ? precios.precioSugerido(a) : null,
                admin && precios.precioAtrasado(a), a.getCategoria());
    }
}
