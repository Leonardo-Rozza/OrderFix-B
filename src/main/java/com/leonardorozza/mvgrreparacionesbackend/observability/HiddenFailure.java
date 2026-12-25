package com.leonardorozza.mvgrreparacionesbackend.observability;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * For the places that answer "unavailable" and must drop the original failure, because it can carry SQL, a token or a
 * customer's data. Without this line nobody could tell why it was unavailable.
 */
public final class HiddenFailure {

    private static final Logger LOG = LoggerFactory.getLogger(HiddenFailure.class);

    private HiddenFailure() { }

    /** @param task what could not be done, in the words of the application */
    public static void note(String task, Throwable failure) {
        LOG.warn("{}: no se pudo completar (causa: {})", task, FailureCause.of(failure));
    }
}
