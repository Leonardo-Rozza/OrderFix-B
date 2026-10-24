package com.leonardorozza.mvgrreparacionesbackend.service.notification;

/** Internal transport only; the caller must accredit tenant, recipient, state and lease. */
public interface RepairReadyEmailTransport {
    /** Permission is mandatory before provider resolution and again immediately before HTTPS. */
    Result send(Request request, Permit permit);

    /** Fresh, committed authorization; false includes unknown authorization outcomes. */
    @FunctionalInterface
    interface Permit {
        boolean allows();
    }

    /** ACCEPTED is provider acceptance, not inbox delivery. PRE_SEND_FAILURE never entered send. */
    enum Result { ACCEPTED, PRE_SEND_FAILURE, UNCERTAIN, DISABLED }

    /** Transient data only: never persist or log this payload or expose it as an HTTP request. */
    record Request(String recipient, String trackingCode) {
        @Override public String toString() { return "RepairReadyEmailRequest[redacted]"; }
    }
}
