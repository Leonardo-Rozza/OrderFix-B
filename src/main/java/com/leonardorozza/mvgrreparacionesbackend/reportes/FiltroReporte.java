package com.leonardorozza.mvgrreparacionesbackend.reportes;

import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.shared.Textos;

import java.util.Objects;

/**
 * Product and category of the report; with nothing chosen everything passes. A loose item is not an article without a
 * category: the charts show them apart.
 */
record FiltroReporte(Long articuloId, String categoria, boolean sinCategoria) {

    FiltroReporte {
        categoria = Textos.limpiarEspacios(categoria);
        if (categoria != null && sinCategoria) {
            throw new BadRequestException("PARAMETRO_INVALIDO", "Elegí una categoría o los productos sin categoría, no las dos cosas.");
        }
    }

    boolean acepta(Long articulo, String suCategoria) {
        return (articuloId == null || articuloId.equals(articulo))
                && (categoria == null || Objects.equals(categoria, suCategoria))
                && (!sinCategoria || articulo != null && suCategoria == null);
    }
}
