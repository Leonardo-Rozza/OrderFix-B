package com.leonardorozza.mvgrreparacionesbackend.importacion;

import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.importacion.RevisionResponse.Estado;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Articulo;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanFeature;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoMovimientoStock;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.ArticuloRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.TallerRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.MovimientoStockRecorder;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.PlanFeatureService;
import com.leonardorozza.mvgrreparacionesbackend.service.precios.PreciosService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/**
 * The part of the import that uses the database. The file is read before, outside the transaction.
 * Lock order, as in the sales: workshop, then articles by id.
 */
@Service
@RequiredArgsConstructor
class CargaArticulos {

    private final ArticuloRepository articuloRepository;
    private final TallerRepository tallerRepository;
    private final TenantService tenantService;
    private final PreciosService preciosService;
    private final PlanFeatureService planFeatureService;
    private final MovimientoStockRecorder movimientoRecorder;

    /** Checked before opening the file, which is the expensive part. */
    @Transactional(readOnly = true)
    public void exigirPlan() {
        planFeatureService.requerir(PlanFeature.INVENTARIO);
    }

    @Transactional(readOnly = true)
    public RevisionResponse revisar(PlanillaExcel planilla, OpcionesImportacion opciones) {
        Long tallerId = tenantService.currentTallerId();
        return new RevisionResponse(decidir(planilla, opciones, tallerId,
                articuloRepository.findAllByTallerIdOrderById(tallerId)).stream()
                .map(RevisorDeFilas.Decision::fila).toList());
    }

    /** All the rows or none. The lock makes a second confirmation of the same file find the articles of the first. */
    @Transactional
    public RevisionResponse.Resultado guardar(PlanillaExcel planilla, OpcionesImportacion opciones) {
        Long tallerId = tenantService.currentTallerId();
        Taller taller = tallerRepository.findByIdForUpdate(tallerId)
                .orElseThrow(() -> new ResourceNotFoundException("Taller no encontrado"));
        List<RevisorDeFilas.Decision> decisiones = decidir(planilla, opciones, tallerId,
                articuloRepository.findAllByTallerIdForUpdate(tallerId));
        Set<Integer> omitidas = opciones.omitidas();
        List<RevisorDeFilas.Decision> elegidas = decisiones.stream()
                .filter(d -> !omitidas.contains(d.fila().fila())).toList();
        List<RevisorDeFilas.Decision> cambios = de(elegidas, Estado.CAMBIA);
        cambios.forEach(d -> {
            d.existente().setCosto(d.fila().costo());
            d.existente().setCostoUsd(d.fila().costoUsd());
            d.existente().setPrecio(d.fila().precio());
        });
        List<RevisorDeFilas.Decision> nuevos = de(elegidas, Estado.NUEVO);
        nuevos.forEach(d -> crear(taller, d));
        int omitidos = de(decisiones, Estado.NUEVO).size() + de(decisiones, Estado.CAMBIA).size()
                - nuevos.size() - cambios.size();
        return new RevisionResponse.Resultado(nuevos.size(), cambios.size(), de(decisiones, Estado.IGUAL).size(),
                de(decisiones, Estado.PROBLEMA).size(), omitidos);
    }

    private List<RevisorDeFilas.Decision> decidir(PlanillaExcel planilla, OpcionesImportacion opciones, Long tallerId,
                                                 List<Articulo> articulos) {
        return new RevisorDeFilas(opciones, preciosService.contexto(tallerId), articulos).revisar(planilla);
    }

    private void crear(Taller taller, RevisorDeFilas.Decision d) {
        RevisionResponse.Fila f = d.fila();
        Articulo guardado = articuloRepository.save(Articulo.builder()
                .taller(taller)
                .nombre(f.nombre())
                .sku(d.codigo())
                .categoria(d.categoria())
                .precio(f.precio() != null ? f.precio() : BigDecimal.ZERO)
                .costo(f.costo())
                .costoUsd(f.costoUsd())
                .stock(f.stock())
                .activo(true)
                .build());
        movimientoRecorder.registrar(guardado, TipoMovimientoStock.STOCK_INICIAL, guardado.getStock(), "Desde Excel", null);
    }

    private static List<RevisorDeFilas.Decision> de(List<RevisorDeFilas.Decision> decisiones, Estado estado) {
        return decisiones.stream().filter(d -> d.fila().estado() == estado).toList();
    }
}
