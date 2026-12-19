package com.leonardorozza.mvgrreparacionesbackend.service.inflacion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Reads the monthly inflation series (variable 27) from the central bank of Argentina. One attempt, fixed URI
 * in production, bounded time and size, no redirects. A response that does not have the expected shape is rejected
 * whole: nothing partial is ever returned.
 */
public class InflacionClient {

    static final int MAX_RESPONSE_BYTES = 64 * 1024;
    private static final URI ENDPOINT =
            URI.create("https://api.bcra.gob.ar/estadisticas/v4.0/Monetarias/27?limit=24");
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final int VARIABLE = 27;
    private static final BigDecimal MIN = BigDecimal.valueOf(-50);
    private static final BigDecimal MAX = BigDecimal.valueOf(100);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpClient client;
    private final URI endpoint;
    private final Duration timeout;

    public InflacionClient() {
        this(ENDPOINT, TIMEOUT, httpClient(TIMEOUT));
    }

    /** Local fixture only: tests point it at a loopback server, there is no production configuration. */
    InflacionClient(URI loopbackOrigin, Duration timeout) {
        this(fixtureEndpoint(loopbackOrigin), timeout, httpClient(timeout));
    }

    private InflacionClient(URI endpoint, Duration timeout, HttpClient client) {
        this.endpoint = endpoint;
        this.timeout = timeout;
        this.client = client;
    }

    private static HttpClient httpClient(Duration timeout) {
        return HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(timeout).version(HttpClient.Version.HTTP_1_1).build();
    }

    private static URI fixtureEndpoint(URI origin) {
        if (!"http".equals(origin.getScheme()) || !"127.0.0.1".equals(origin.getHost())) {
            throw new IllegalArgumentException("Inflation client fixture must be loopback.");
        }
        return origin.resolve("/");
    }

    /** @return first day of month to percentage, for every month the source returned */
    public Map<LocalDate, BigDecimal> fetch() {
        CompletableFuture<HttpResponse<byte[]>> pending = null;
        try {
            HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(timeout)
                    .header("Accept", "application/json").header("Accept-Encoding", "identity").GET().build();
            pending = client.sendAsync(request, ignored -> new LimitedBody());
            HttpResponse<byte[]> response = pending.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
            if (response.statusCode() != 200) {
                throw new InflacionUnavailableException("Inflation source answered " + response.statusCode() + ".");
            }
            return parse(response.body());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new InflacionUnavailableException("Inflation request was interrupted.");
        } catch (ExecutionException | TimeoutException | RuntimeException failure) {
            if (failure instanceof InflacionUnavailableException known) {
                throw known;
            }
            throw new InflacionUnavailableException("Inflation request failed: " + failure.getClass().getSimpleName());
        } finally {
            if (pending != null && !pending.isDone()) pending.cancel(true);
        }
    }

    private static Map<LocalDate, BigDecimal> parse(byte[] body) {
        JsonNode results;
        try {
            JsonNode root = JSON.readTree(body);
            results = root == null ? null : root.get("results");
        } catch (IOException invalid) {
            throw invalid("not JSON");
        }
        if (results == null || !results.isArray() || results.size() != 1) throw invalid("shape");
        JsonNode serie = results.get(0);
        JsonNode detalle = serie.get("detalle");
        if (!serie.path("idVariable").isInt() || serie.get("idVariable").intValue() != VARIABLE
                || detalle == null || !detalle.isArray() || detalle.isEmpty()) {
            throw invalid("shape");
        }
        Map<LocalDate, BigDecimal> values = new LinkedHashMap<>();
        for (JsonNode item : detalle) {
            JsonNode fecha = item.get("fecha");
            JsonNode valor = item.get("valor");
            if (fecha == null || !fecha.isTextual() || valor == null || !valor.isNumber()) throw invalid("item");
            BigDecimal value = valor.decimalValue();
            if (value.compareTo(MIN) < 0 || value.compareTo(MAX) > 0) throw invalid("range");
            LocalDate month;
            try {
                month = YearMonth.from(LocalDate.parse(fecha.textValue())).atDay(1);
            } catch (DateTimeParseException notADate) {
                throw invalid("date");
            }
            if (values.put(month, value) != null) throw invalid("duplicate month");
        }
        return values;
    }

    private static InflacionUnavailableException invalid(String what) {
        return new InflacionUnavailableException("Inflation response is not valid (" + what + ").");
    }

    /** Stops reading past the size limit instead of buffering an unbounded body. */
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private Flow.Subscription subscription;

        @Override public CompletionStage<byte[]> getBody() { return result; }

        @Override public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            subscription.request(1);
        }

        @Override public void onNext(List<ByteBuffer> buffers) {
            if (result.isDone()) return;
            for (ByteBuffer buffer : buffers) {
                if (buffer.remaining() > MAX_RESPONSE_BYTES - bytes.size()) {
                    subscription.cancel();
                    result.completeExceptionally(new IOException("Inflation response is too large."));
                    return;
                }
                byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }

        @Override public void onError(Throwable failure) {
            result.completeExceptionally(new IOException("Inflation transport failed."));
        }

        @Override public void onComplete() { result.complete(bytes.toByteArray()); }
    }
}
