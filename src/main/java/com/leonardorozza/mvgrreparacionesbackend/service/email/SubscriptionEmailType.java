package com.leonardorozza.mvgrreparacionesbackend.service.email;

/** The plan emails to the workshop owner; stored by name in suscripcion_email_eventos. */
public enum SubscriptionEmailType {
    PRO_ACTIVADO, PAGO_RECIBIDO, PRO_RECUPERADO, COBRO_RECHAZADO,
    RENOVACION_CANCELADA, PRO_POR_TERMINAR, PRO_TERMINADO, PRUEBA_POR_TERMINAR,
    PRECIO_POR_CAMBIAR
}
