package com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums;

/** Why the stock of an article changed. */
public enum TipoMovimientoStock {
    /** The article was created with stock. */
    STOCK_INICIAL,
    /** Manual adjustment from the inventory screen. */
    AJUSTE,
    /** A repair part linked to the article consumed stock. */
    REPUESTO_AGREGADO,
    /** A linked repair part changed quantity or article, or was unlinked. */
    REPUESTO_MODIFICADO,
    /** A linked repair part was deleted and its stock came back. */
    REPUESTO_QUITADO,
    /** The order was cancelled and the part's stock came back. */
    DEVUELTO_AL_CANCELAR,
    /** Sold at the counter. */
    VENTA,
    /** The sale was voided and its products came back. */
    VENTA_ANULADA
}
