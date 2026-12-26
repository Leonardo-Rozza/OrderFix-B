package com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums;

/**
 * Naturaleza de una línea de presupuesto: mano de obra o repuesto. Permite
 * discriminar el total (el cliente quiere ver el desglose y el taller, el margen).
 * {@link #SIN_DESGLOSE} es un precio total cerrado: va solo y no cuenta como ninguna de las dos.
 */
public enum TipoItemPresupuesto {
    MANO_DE_OBRA,
    REPUESTO,
    SIN_DESGLOSE
}
