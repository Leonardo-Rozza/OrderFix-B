package com.leonardorozza.mvgrreparacionesbackend.service.precios;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Articulo;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * What a request needs to price articles: the dollar rate in use and the workshop's markup, read once. Every list
 * shares one instance, so converting a thousand articles costs no extra query.
 *
 * @param tasa    dollar rate in use, null when there is none (no published day and no own rate)
 * @param recargo markup on cost in percent, null until the ADMIN sets it
 */
public record PreciosContexto(BigDecimal tasa, BigDecimal recargo) {

    /** Cost in pesos: the peso cost, or the dollar cost at the rate in use, rounded to cents (HALF_UP). */
    public BigDecimal costoEnPesos(Articulo articulo) {
        return costoEnPesos(articulo.getCosto(), articulo.getCostoUsd());
    }

    public BigDecimal costoEnPesos(BigDecimal costo, BigDecimal costoUsd) {
        if (costo != null) {
            return costo;
        }
        if (costoUsd == null || tasa == null) {
            return null;
        }
        return costoUsd.multiply(tasa).setScale(2, RoundingMode.HALF_UP);
    }

    public BigDecimal precioSugerido(Articulo articulo) {
        return PrecioSugerido.calcular(costoEnPesos(articulo), recargo);
    }

    public boolean precioAtrasado(Articulo articulo) {
        return PrecioSugerido.atrasado(articulo.getPrecio(), precioSugerido(articulo));
    }
}
