package com.leonardorozza.mvgrreparacionesbackend.service.dolar;

import com.leonardorozza.mvgrreparacionesbackend.service.bcra.BcraSeriesClient;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.util.function.UnaryOperator;

/**
 * Reads the retail dollar rate, seller average (central bank series 4), keyed by the published day. The last ten
 * published days are enough: the job only needs the newest one and a few days of history. Transport, limits and
 * validation live in {@link BcraSeriesClient}.
 */
public class DolarClient extends BcraSeriesClient<DolarUnavailableException> {

    static final int MAX_RESPONSE_BYTES = BcraSeriesClient.MAX_RESPONSE_BYTES;
    private static final URI ENDPOINT = URI.create("https://api.bcra.gob.ar/estadisticas/v4.0/Monetarias/4?limit=10");
    private static final int VARIABLE = 4;
    /** Keeps every product of a rate and a cost inside NUMERIC(10,2): 9999.99 x 9999.99 < 99999999.99. */
    static final BigDecimal MIN = BigDecimal.ONE;
    static final BigDecimal MAX = new BigDecimal("9999.99");
    private static final UnaryOperator<LocalDate> PUBLISHED_DAY = date -> date;

    public DolarClient() {
        super("Dollar rate", ENDPOINT, VARIABLE, MIN, MAX, PUBLISHED_DAY, DolarUnavailableException::new,
                DEFAULT_TIMEOUT);
    }

    /** Local fixture only: tests point it at a loopback server, there is no production configuration. */
    DolarClient(URI loopbackOrigin, Duration timeout) {
        super("Dollar rate", fixtureEndpoint(loopbackOrigin), VARIABLE, MIN, MAX, PUBLISHED_DAY,
                DolarUnavailableException::new, timeout);
    }
}
