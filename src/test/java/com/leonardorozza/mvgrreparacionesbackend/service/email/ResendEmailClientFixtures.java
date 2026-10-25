package com.leonardorozza.mvgrreparacionesbackend.service.email;

import java.net.URI;
import java.time.Duration;

/** Cross-package test access to the client's strict, loopback-only transport fixture. */
public final class ResendEmailClientFixtures {
    private ResendEmailClientFixtures() { }

    public static ResendEmailClient loopback(String syntheticKey, URI origin, Duration timeout) {
        return new ResendEmailClient(syntheticKey, origin, timeout);
    }
}
