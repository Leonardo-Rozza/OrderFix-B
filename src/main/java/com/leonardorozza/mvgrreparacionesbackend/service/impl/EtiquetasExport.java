package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoPago;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoPresupuesto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.MetodoPago;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoPresupuesto;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;

/** Textos legibles (castellano rioplatense) para los valores internos que muestra el Excel. */
final class EtiquetasExport {
    private EtiquetasExport() { }

    /** Las etiquetas de la app, salvo cancelada y abandonada: el reporte habla de la orden, que es femenina. */
    static String estadoOrden(EstadoReparacion estado) {
        return switch (estado) {
            case CANCELADO -> "Cancelada";
            case ABANDONADO -> "Abandonada";
            default -> estado.etiqueta();
        };
    }

    static String estadoPago(EstadoPago estado) {
        return switch (estado) {
            case SIN_COBRAR -> "Sin cobrar";
            case PARCIAL -> "Cobro parcial";
            case PAGADO -> "Pagado";
        };
    }

    static String metodo(MetodoPago metodo) {
        return switch (metodo) {
            case EFECTIVO -> "Efectivo";
            case TRANSFERENCIA -> "Transferencia";
            case TARJETA -> "Tarjeta";
            case MERCADOPAGO -> "MercadoPago";
            case OTRO -> "Otro";
        };
    }

    static String tipoPresupuesto(TipoPresupuesto tipo) {
        return switch (tipo) {
            case ORIGINAL -> "Original";
            case ADICIONAL -> "Adicional";
        };
    }

    static String estadoPresupuesto(EstadoPresupuesto estado) {
        return switch (estado) {
            case PENDIENTE -> "Pendiente";
            case APROBADO -> "Aprobado";
            case RECHAZADO -> "Rechazado";
            case VENCIDO -> "Vencido";
        };
    }
}
