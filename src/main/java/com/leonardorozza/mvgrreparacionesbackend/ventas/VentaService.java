package com.leonardorozza.mvgrreparacionesbackend.ventas;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.config.security.RolActual;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.*;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Articulo;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Cobro;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanFeature;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoMovimientoStock;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.*;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.MovimientoStockRecorder;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.PlanFeatureService;
import com.leonardorozza.mvgrreparacionesbackend.service.precios.PreciosContexto;
import com.leonardorozza.mvgrreparacionesbackend.service.precios.PreciosService;
import com.leonardorozza.mvgrreparacionesbackend.ventas.http.*;
import com.leonardorozza.mvgrreparacionesbackend.ventas.persistence.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Counter sales. The sale, its cobro and the stock are written in one transaction or not at all.
 * Lock order: workshop (number and retries), then articles by id; voiding locks the sale,
 * then the workshop (shared) and the articles.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class VentaService {

    /** How long the seller can undo their own sale without an ADMIN. */
    static final Duration MARGEN_PARA_DESHACER = Duration.ofMinutes(10);
    private static final BigDecimal TOTAL_MAXIMO = new BigDecimal("99999999.99");

    private final VentaRepository ventaRepository;
    private final VentaItemRepository itemRepository;
    private final CobroRepository cobroRepository;
    private final ArticuloRepository articuloRepository;
    private final TallerRepository tallerRepository;
    private final UserRepository userRepository;
    private final TenantService tenantService;
    private final PlanFeatureService planFeatureService;
    private final MovimientoStockRecorder movimientoRecorder;
    private final PreciosService preciosService;
    private final BusinessCalendar calendar;

    public VentaResponse vender(VentaRequest request) {
        planFeatureService.requerir(PlanFeature.VENTAS);
        Long tallerId = tenantService.currentTallerId();
        // Serializes the workshop's sales: the next number is safe and a retry sees the first attempt.
        tallerRepository.findByIdForUpdate(tallerId)
                .orElseThrow(() -> new ResourceNotFoundException("Taller no encontrado con ID: " + tallerId));
        Optional<Venta> anterior = ventaRepository.findByTallerIdAndOperacionId(tallerId, request.operacionId());
        if (anterior.isPresent()) {
            return respuestaDelReintento(anterior.get(), request);
        }
        BigDecimal total = request.items().stream()
                .map(item -> item.precio().multiply(BigDecimal.valueOf(item.cantidad())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.compareTo(TOTAL_MAXIMO) > 0) {
            throw new BadRequestException("TOTAL_DEMASIADO_ALTO", "El total es demasiado alto. Revisá los precios y las cantidades.");
        }

        Map<Long, Articulo> articulos = bloquearArticulos(
                request.items().stream().map(VentaRequest.Item::articuloId).toList(), tallerId);
        exigirDisponibles(articulos, request.items());

        User vendedor = usuarioActual(tallerId);
        Venta venta = Venta.builder()
                .taller(tenantService.currentTallerRef())
                .numero(ventaRepository.ultimoNumero(tallerId) + 1)
                .total(total)
                .operacionId(request.operacionId())
                .vendedor(vendedor)
                .vendedorNombre(vendedor.getUsername())
                .build();
        PreciosContexto precios = articulos.isEmpty() ? null : preciosService.contexto(tallerId);
        int posicion = 0;
        for (VentaRequest.Item item : request.items()) {
            Articulo articulo = articulos.get(item.articuloId());
            venta.getItems().add(VentaItem.builder()
                    .venta(venta).taller(venta.getTaller()).posicion(posicion++)
                    .articulo(articulo)
                    .nombre(articulo != null ? articulo.getNombre() : item.nombre())
                    .cantidad(item.cantidad()).precio(item.precio())
                    .costo(articulo != null ? precios.costoEnPesos(articulo) : null)
                    .build());
        }
        ventaRepository.save(venta);
        for (VentaItem item : venta.getItems()) {
            moverStock(item, -item.getCantidad(), TipoMovimientoStock.VENTA, "Venta N.º " + venta.getNumero());
        }
        Cobro cobro = cobroRepository.save(Cobro.builder()
                .venta(venta).taller(venta.getTaller()).monto(total)
                .metodo(request.metodo()).referencia(request.referencia())
                .registradoPor(vendedor).registradoPorNombre(vendedor.getUsername())
                .build());
        return aRespuesta(venta, venta.getItems(), cobro);
    }

    @Transactional(readOnly = true)
    public Page<VentaResponse> listar(LocalDate desde, LocalDate hasta, Pageable pageable) {
        Long tallerId = tenantService.currentTallerId();
        LocalDate hoy = calendar.hoy();
        LocalDate d = desde != null ? desde : hoy;
        LocalDate h = hasta != null ? hasta : hoy;
        if (d.getYear() < 1 || h.getYear() > 9999) {
            throw new BadRequestException("FECHA_INVALIDA", "Revisá las fechas del período.");
        }
        boolean admin = RolActual.esAdmin();
        if (!admin && (!hoy.equals(d) || !hoy.equals(h))) {
            throw new ForbiddenException("VENTAS_SOLO_DEL_DIA", "Solo podés ver tus ventas de hoy.");
        }
        // The query fixes the order (newest first); ignore any client sort.
        Page<Venta> pagina = ventaRepository.listar(tallerId, admin ? null : usuarioActual(tallerId).getId(),
                calendar.inicioDelDia(d), calendar.inicioDelDia(h.plusDays(1)),
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
        if (pagina.isEmpty()) {
            return pagina.map(venta -> null);
        }
        List<Long> ids = pagina.getContent().stream().map(Venta::getId).toList();
        Map<Long, List<VentaItem>> items = itemRepository.deVentas(ids).stream()
                .collect(Collectors.groupingBy(item -> item.getVenta().getId()));
        Map<Long, Cobro> cobros = cobroRepository.findByVentaIdInOrderByIdAsc(ids).stream()
                .collect(Collectors.toMap(cobro -> cobro.getVenta().getId(), cobro -> cobro, (primero, otro) -> primero));
        return pagina.map(venta -> aRespuesta(venta, items.get(venta.getId()), cobros.get(venta.getId())));
    }

    @Transactional(readOnly = true)
    public VentaResponse obtener(Long id) {
        Long tallerId = tenantService.currentTallerId();
        Venta venta = visible(ventaRepository.findByIdAndTallerId(id, tallerId), id);
        return aRespuesta(venta, venta.getItems(), cobroDe(venta));
    }

    public VentaResponse anular(Long id, VentaAnulacionRequest request) {
        planFeatureService.requerir(PlanFeature.VENTAS);
        Long tallerId = tenantService.currentTallerId();
        Venta venta = visible(ventaRepository.findByIdAndTallerIdForUpdate(id, tallerId), id);
        if (venta.estaAnulada()) {
            throw new ConflictException("VENTA_YA_ANULADA", "La venta ya está anulada.");
        }
        if (!puedeAnular(venta)) {
            throw new ForbiddenException("VENTA_ANULAR_SOLO_ADMIN",
                    "Pasaron más de " + MARGEN_PARA_DESHACER.toMinutes() + " minutos. Pedile a un administrador que la anule.");
        }
        User usuario = usuarioActual(tallerId);
        tallerRepository.findByIdForShare(tallerId);
        LocalDateTime ahora = LocalDateTime.now();
        List<Cobro> cobros = cobroRepository.findByVentaIdInOrderByIdAsc(List.of(venta.getId()));
        cobros.forEach(cobro -> cobro.anular(ahora, usuario, request.motivo()));
        if (request.devolverStock()) {
            bloquearArticulos(venta.getItems().stream()
                    .map(item -> item.getArticulo() == null ? null : item.getArticulo().getId()).toList(), tallerId);
            for (VentaItem item : venta.getItems()) {
                moverStock(item, item.getCantidad(), TipoMovimientoStock.VENTA_ANULADA,
                        "Venta N.º " + venta.getNumero() + " anulada: " + request.motivo());
            }
        }
        venta.anular(ahora, usuario, request.motivo(), request.devolverStock());
        return aRespuesta(venta, venta.getItems(), cobros.getFirst());
    }

    private VentaResponse respuestaDelReintento(Venta venta, VentaRequest request) {
        Cobro cobro = cobroDe(venta);
        boolean igual = cobro.getMetodo() == request.metodo()
                && Objects.equals(cobro.getReferencia(), request.referencia())
                && venta.getItems().size() == request.items().size();
        for (int i = 0; igual && i < venta.getItems().size(); i++) {
            VentaItem vendido = venta.getItems().get(i);
            VentaRequest.Item pedido = request.items().get(i);
            Long articuloId = vendido.getArticulo() == null ? null : vendido.getArticulo().getId();
            igual = Objects.equals(articuloId, pedido.articuloId())
                    && vendido.getCantidad() == pedido.cantidad()
                    && vendido.getPrecio().compareTo(pedido.precio()) == 0
                    // The name of an article may have changed since; a loose item is its name.
                    && (articuloId != null || vendido.getNombre().equals(pedido.nombre()));
        }
        if (!igual) {
            throw new ConflictException("VENTA_OPERACION_CONFLICTO",
                    "Esta venta ya se registró con otros datos. Revisala en la lista de ventas.",
                    Map.of("ventaId", venta.getId(), "numero", venta.getNumero()));
        }
        return aRespuesta(venta, venta.getItems(), cobro);
    }

    /** Always by ascending id, like repair parts: two sales of the same products never wait for each other in a circle. */
    private Map<Long, Articulo> bloquearArticulos(List<Long> ids, Long tallerId) {
        Map<Long, Articulo> articulos = new HashMap<>();
        for (Long id : ids.stream().filter(Objects::nonNull).collect(Collectors.toCollection(TreeSet::new))) {
            articulos.put(id, articuloRepository.findByIdAndTallerIdForUpdate(id, tallerId)
                    .orElseThrow(() -> new ResourceNotFoundException("Artículo no encontrado con ID: " + id)));
        }
        return articulos;
    }

    private void exigirDisponibles(Map<Long, Articulo> articulos, List<VentaRequest.Item> items) {
        Map<Long, Integer> pedido = new LinkedHashMap<>();
        for (VentaRequest.Item item : items) {
            if (item.articuloId() != null) {
                pedido.merge(item.articuloId(), item.cantidad(), Integer::sum);
            }
        }
        pedido.forEach((id, cantidad) -> {
            Articulo articulo = articulos.get(id);
            if (!articulo.isActivo()) {
                throw new ConflictException("ARTICULO_ARCHIVADO",
                        "'" + articulo.getNombre() + "' está archivado. Reactivalo para venderlo.", Map.of("articuloId", id));
            }
            if (articulo.getStock() < cantidad) {
                throw new BadRequestException("STOCK_INSUFICIENTE",
                        "Stock insuficiente de '" + articulo.getNombre() + "' (disponible: " + articulo.getStock()
                                + ", pedido: " + cantidad + ").",
                        Map.of("articuloId", id, "stock", articulo.getStock(), "cantidad", cantidad));
            }
        });
    }

    private void moverStock(VentaItem item, int delta, TipoMovimientoStock tipo, String motivo) {
        Articulo articulo = item.getArticulo();
        if (articulo == null) {
            return;
        }
        long stock = (long) articulo.getStock() + delta;
        if (stock > Integer.MAX_VALUE) {
            throw new BadRequestException("El stock resultante excede el máximo permitido.");
        }
        articulo.setStock((int) stock);
        movimientoRecorder.registrar(articulo, tipo, delta, motivo, null);
    }

    /** An employee only knows their own sales of today; anything else does not exist for them. */
    private Venta visible(Optional<Venta> encontrada, Long id) {
        return encontrada
                .filter(venta -> RolActual.esAdmin()
                        || (esDelUsuarioActual(venta) && !venta.getCreatedAt().isBefore(calendar.inicioDelDia(calendar.hoy()))))
                .orElseThrow(() -> new ResourceNotFoundException("Venta no encontrada con ID: " + id));
    }

    private boolean puedeAnular(Venta venta) {
        return !venta.estaAnulada() && (RolActual.esAdmin() || (esDelUsuarioActual(venta)
                && venta.getCreatedAt().isAfter(LocalDateTime.now().minus(MARGEN_PARA_DESHACER))));
    }

    private Cobro cobroDe(Venta venta) {
        return cobroRepository.findByVentaIdInOrderByIdAsc(List.of(venta.getId())).getFirst();
    }

    private VentaResponse aRespuesta(Venta venta, List<VentaItem> items, Cobro cobro) {
        boolean admin = RolActual.esAdmin();
        return new VentaResponse(venta.getId(), venta.getNumero(), venta.getCreatedAt(), venta.getTotal(),
                cobro.getMetodo(), cobro.getReferencia(), venta.getVendedorNombre(),
                venta.estaAnulada() ? VentaResponse.Estado.ANULADA : VentaResponse.Estado.ACTIVA,
                venta.getAnuladaAt(), venta.getAnuladaPorNombre(), venta.getMotivoAnulacion(), venta.isStockDevuelto(),
                puedeAnular(venta),
                items.stream().map(item -> new VentaResponse.Item(
                        item.getArticulo() == null ? null : item.getArticulo().getId(),
                        item.getNombre(), item.getCantidad(), item.getPrecio(), item.subtotal(),
                        admin ? item.getCosto() : null)).toList());
    }

    private static boolean esDelUsuarioActual(Venta venta) {
        return venta.getVendedor() != null && venta.getVendedor().getId().equals(usuarioIdActual());
    }

    private static Long usuarioIdActual() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof AuthenticatedUserPrincipal principal
                ? principal.getUserId() : null;
    }

    private User usuarioActual(Long tallerId) {
        return Optional.ofNullable(usuarioIdActual())
                .flatMap(id -> userRepository.findByIdAndTallerId(id, tallerId))
                .orElseThrow(() -> new UnauthorizedException("No se pudo resolver el usuario autenticado."));
    }
}
