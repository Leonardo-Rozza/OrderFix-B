package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

/** How the customer was told. {@link #EMAIL} is written by the system when the ready email is accepted. */
public enum CanalAviso {
    WHATSAPP,
    MANUAL,
    EMAIL;

    /** Channels an employee can record; the email notice exists only because the system sent the email. */
    public boolean registrableDesdeCliente() {
        return this != EMAIL;
    }
}
