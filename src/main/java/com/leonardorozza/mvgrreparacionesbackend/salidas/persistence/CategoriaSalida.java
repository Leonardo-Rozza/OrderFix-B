package com.leonardorozza.mvgrreparacionesbackend.salidas.persistence;

/** What the money went out for. The list is closed so that a period can be added up by category. */
public enum CategoriaSalida {
    MERCADERIA(false),
    ENVIOS(false),
    SERVICIOS(false),
    SUELDOS(true),
    RETIRO(true),
    OTRO(false);

    private final boolean soloTitular;

    CategoriaSalida(boolean soloTitular) {
        this.soloTitular = soloTitular;
    }

    /** Salaries and the owner's withdrawals are not something an employee registers. */
    public boolean esSoloDelTitular() {
        return soloTitular;
    }
}
