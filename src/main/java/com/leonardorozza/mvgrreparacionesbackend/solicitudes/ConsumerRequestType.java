package com.leonardorozza.mvgrreparacionesbackend.solicitudes;

/** What somebody can ask for from the public buttons. */
public enum ConsumerRequestType {
    /** Stop paying PRO and keep the account. */
    BAJA_PLAN("BAJ", "baja de PRO"),
    /** Close the account of the workshop. */
    BAJA_CUENTA("BAJ", "cierre de cuenta"),
    /** Withdraw from a contract made in the last ten days. */
    ARREPENTIMIENTO("ARR", "arrepentimiento");

    private final String prefix;
    private final String label;

    ConsumerRequestType(String prefix, String label) {
        this.prefix = prefix;
        this.label = label;
    }

    String prefix() { return prefix; }

    /** Completes "pedido de …". */
    String label() { return label; }
}
