package com.leonardorozza.mvgrreparacionesbackend.service.notification;

/** Internal transport only; a future durable worker must accredit tenant, recipient, state and lease. */
public interface RepairReadyEmailTransport {
    Result send(Request request);

    /** ACCEPTED is SMTP acceptance, not inbox delivery. PRE_SEND_FAILURE never entered send. */
    enum Result { ACCEPTED, PRE_SEND_FAILURE, UNCERTAIN, DISABLED }

    /** Transient data only: never persist or log this payload or expose it as an HTTP request. */
    record Request(String recipient, String trackingCode) {
        @Override public String toString() { return "RepairReadyEmailRequest[redacted]"; }
    }
}
