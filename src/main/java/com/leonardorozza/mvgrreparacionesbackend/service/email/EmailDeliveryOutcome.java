package com.leonardorozza.mvgrreparacionesbackend.service.email;

/** Internal outcomes only; provider acceptance is never proof of inbox delivery. */
public enum EmailDeliveryOutcome {
    ACCEPTED, DISABLED, DAILY_LIMIT, COOLDOWN, UNAVAILABLE, PRE_SEND_FAILURE, UNCERTAIN
}
