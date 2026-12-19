package com.leonardorozza.mvgrreparacionesbackend.service.inflacion;

import com.leonardorozza.mvgrreparacionesbackend.service.bcra.BcraSeriesClient;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.function.UnaryOperator;

/**
 * Reads the monthly inflation series (variable 27) from the central bank of Argentina, keyed by the first day of
 * the month. Transport, limits and validation live in {@link BcraSeriesClient}.
 */
public class InflacionClient extends BcraSeriesClient<InflacionUnavailableException> {

    static final int MAX_RESPONSE_BYTES = BcraSeriesClient.MAX_RESPONSE_BYTES;
    private static final URI ENDPOINT =
            URI.create("https://api.bcra.gob.ar/estadisticas/v4.0/Monetarias/27?limit=24");
    private static final int VARIABLE = 27;
    private static final BigDecimal MIN = BigDecimal.valueOf(-50);
    private static final BigDecimal MAX = BigDecimal.valueOf(100);
    private static final UnaryOperator<LocalDate> FIRST_OF_MONTH = date -> YearMonth.from(date).atDay(1);

    public InflacionClient() {
        super("Inflation", ENDPOINT, VARIABLE, MIN, MAX, FIRST_OF_MONTH, InflacionUnavailableException::new,
                DEFAULT_TIMEOUT);
    }

    /** Local fixture only: tests point it at a loopback server, there is no production configuration. */
    InflacionClient(URI loopbackOrigin, Duration timeout) {
        super("Inflation", fixtureEndpoint(loopbackOrigin), VARIABLE, MIN, MAX, FIRST_OF_MONTH,
                InflacionUnavailableException::new, timeout);
    }
}
