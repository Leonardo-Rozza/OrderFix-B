package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

/** Why an order is on the list of customers to notify. */
public enum MotivoAviso {
    /** Nobody has told the customer since the order entered its current state. */
    SIN_AVISAR,
    /** A ready order whose last notice is old enough: time to remind the customer to pick it up. */
    RECORDAR_RETIRO
}
