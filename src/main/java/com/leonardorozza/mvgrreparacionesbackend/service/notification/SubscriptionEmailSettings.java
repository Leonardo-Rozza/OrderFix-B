package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** With the flag off, mail disabled or a recovery quarantine nothing is captured, scanned or sent. */
@Component
public class SubscriptionEmailSettings {
    private final boolean active;

    public SubscriptionEmailSettings(@Value("${ordenfix.suscripciones.email.enabled:false}") boolean enabled,
            @Value("${mail.enabled:false}") boolean mailEnabled,
            @Value("${ordenfix.recovery.quarantine:false}") String quarantine) {
        this.active = enabled && mailEnabled && "false".equals(quarantine);
    }

    public boolean active() {
        return active;
    }
}
