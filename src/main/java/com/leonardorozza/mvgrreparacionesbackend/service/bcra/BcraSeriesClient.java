package com.leonardorozza.mvgrreparacionesbackend.service.bcra;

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
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Reads one series of the central bank of Argentina (statistics API v4.0). One attempt, fixed URI in production,
 * bounded time and size, no redirects. A response that does not have the expected shape is rejected whole: nothing
 * partial is ever returned. Failures are raised as the caller's own exception type and never carry the body.
 */
public class BcraSeriesClient<F extends RuntimeException> {

    public static final int MAX_RESPONSE_BYTES = 64 * 1024;
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(10);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String name;
    private final int variable;
    private final BigDecimal min;
    private final BigDecimal max;
    private final UnaryOperator<LocalDate> key;
    private final Function<String, F> failure;
    private final HttpClient client;
    private final URI endpoint;
    private final Duration timeout;

    /**
     * @param name    how the series is called in log messages, e.g. "Inflation"
     * @param key     maps the published date to the key of the returned map (e.g. first day of the month)
     * @param failure builds the caller's exception from a message
     */
    protected BcraSeriesClient(String name, URI endpoint, int variable, BigDecimal min, BigDecimal max,
                               UnaryOperator<LocalDate> key, Function<String, F> failure, Duration timeout) {
        this.name = name;
        this.endpoint = endpoint;
        this.variable = variable;
        this.min = min;
        this.max = max;
        this.key = key;
        this.failure = failure;
        this.timeout = timeout;
        this.client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(timeout).version(HttpClient.Version.HTTP_1_1).build();
    }

    /** Tests point a client at a loopback server; there is no production configuration. */
    protected static URI fixtureEndpoint(URI origin) {
        if (!"http".equals(origin.getScheme()) || !"127.0.0.1".equals(origin.getHost())) {
            throw new IllegalArgumentException("The central bank client fixture must be loopback.");
        }
        return origin.resolve("/");
    }

    /** @return published value by key, for every day the source returned */
    public Map<LocalDate, BigDecimal> fetch() {
        CompletableFuture<HttpResponse<byte[]>> pending = null;
        try {
            HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(timeout)
                    .header("Accept", "application/json").header("Accept-Encoding", "identity").GET().build();
            pending = client.sendAsync(request, ignored -> new LimitedBody());
            HttpResponse<byte[]> response = pending.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
            if (response.statusCode() != 200) {
                throw failure.apply(name + " source answered " + response.statusCode() + ".");
            }
            return parse(response.body());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw failure.apply(name + " request was interrupted.");
        } catch (ExecutionException | TimeoutException | RuntimeException problem) {
            if (problem instanceof RuntimeException runtime && isOurs(runtime)) {
                throw runtime;
            }
            throw failure.apply(name + " request failed: " + problem.getClass().getSimpleName());
        } finally {
            if (pending != null && !pending.isDone()) pending.cancel(true);
        }
    }

    private boolean isOurs(RuntimeException problem) {
        return problem.getClass().equals(failure.apply("").getClass());
    }

    private Map<LocalDate, BigDecimal> parse(byte[] body) {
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
        if (!serie.path("idVariable").isInt() || serie.get("idVariable").intValue() != variable
                || detalle == null || !detalle.isArray() || detalle.isEmpty()) {
            throw invalid("shape");
        }
        Map<LocalDate, BigDecimal> values = new LinkedHashMap<>();
        for (JsonNode item : detalle) {
            JsonNode fecha = item.get("fecha");
            JsonNode valor = item.get("valor");
            if (fecha == null || !fecha.isTextual() || valor == null || !valor.isNumber()) throw invalid("item");
            BigDecimal value = valor.decimalValue();
            if (value.compareTo(min) < 0 || value.compareTo(max) > 0) throw invalid("range");
            LocalDate date;
            try {
                date = key.apply(LocalDate.parse(fecha.textValue()));
            } catch (DateTimeParseException notADate) {
                throw invalid("date");
            }
            if (values.put(date, value) != null) throw invalid("duplicate date");
        }
        return values;
    }

    private F invalid(String what) {
        return failure.apply(name + " response is not valid (" + what + ").");
    }

    /** Stops reading past the size limit instead of buffering an unbounded body. */
    private final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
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
                    result.completeExceptionally(new IOException(name + " response is too large."));
                    return;
                }
                byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }

        @Override public void onError(Throwable problem) {
            result.completeExceptionally(new IOException(name + " transport failed."));
        }

        @Override public void onComplete() { result.complete(bytes.toByteArray()); }
    }
}
