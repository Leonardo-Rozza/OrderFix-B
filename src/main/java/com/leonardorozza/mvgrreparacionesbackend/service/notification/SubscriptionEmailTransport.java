package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.service.email.SubscriptionEmailTemplate;

/** Internal transport only; the caller accredits tenant, recipient, truth and lease. */
public interface SubscriptionEmailTransport {
    /** Permission is mandatory before provider resolution and again immediately before HTTPS. */
    Result send(Request request, Permit permit);

    @FunctionalInterface
    interface Permit {
        boolean allows();
    }

    /** ACCEPTED is provider acceptance, not inbox delivery. PRE_SEND_FAILURE never entered send. */
    enum Result { ACCEPTED, PRE_SEND_FAILURE, UNCERTAIN, DISABLED }

    /** Transient data only: never persist or log it. */
    record Request(String recipient, SubscriptionEmailTemplate.Notice notice) {
        @Override public String toString() { return "SubscriptionEmailRequest[redacted]"; }
    }
}
