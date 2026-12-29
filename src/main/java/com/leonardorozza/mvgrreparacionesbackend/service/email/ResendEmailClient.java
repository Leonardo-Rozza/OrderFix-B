package com.leonardorozza.mvgrreparacionesbackend.service.email;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/** Server-side HTTPS transport. Callers must consume their permit after preparation and before send. */
public final class ResendEmailClient implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(ResendEmailClient.class);
    static final int MAX_RESPONSE_BYTES = 16_384;
    private static final URI ENDPOINT = URI.create("https://api.resend.com/emails");
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_-]{1,512}");
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(16)
                    .maxStringLength(1024).maxNameLength(128).maxNumberLength(32).build()).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final String apiKey;
    private final HttpClient client;
    private final URI endpoint;
    private final Duration timeout;
    private final AtomicBoolean closed = new AtomicBoolean();

    /** Missing credentials do not break a disabled application; prepare rejects them before admission is consumed. */
    public ResendEmailClient(String apiKey) {
        this(apiKey, ENDPOINT, TIMEOUT, httpClient(TIMEOUT));
    }

    /** Owned local fixture only. There is no production endpoint configuration. */
    ResendEmailClient(String apiKey, URI loopback, Duration timeout) {
        this(apiKey, fixtureEndpoint(loopback, timeout), timeout, httpClient(timeout));
    }

    /** Deterministic transport-failure fixture; its request still targets the fixed production URI. */
    ResendEmailClient(String apiKey, HttpClient client) {
        this(apiKey, ENDPOINT, TIMEOUT, client);
    }

    private ResendEmailClient(String apiKey, URI endpoint, Duration timeout, HttpClient client) {
        this.apiKey = apiKey;
        this.endpoint = endpoint;
        this.timeout = timeout;
        this.client = client;
    }

    /** Pure local validation/serialization: no provider request, reservation, or permit consumption. */
    public Prepared prepare(Message message) {
        if (closed.get() || apiKey == null || !KEY.matcher(apiKey).matches()) {
            throw new IllegalStateException("Email transport is not configured.");
        }
        if (message == null) throw invalidMessage(Reason.MESSAGE);
        if (!isValidMailbox(message.from())) throw invalidMessage(Reason.SENDER);
        if (!isValidMailbox(message.recipient())) throw invalidMessage(Reason.RECIPIENT);
        if (!header(message.subject())) throw invalidMessage(Reason.SUBJECT);
        if (message.html() == null || message.html().isBlank()) throw invalidMessage(Reason.BODY);
        try {
            var payload = JSON.createObjectNode();
            payload.put("from", message.from());
            payload.putArray("to").add(message.recipient());
            // Losing the email is worse than losing the shortcut to answer it, so an unusable address is left out.
            if (isValidMailbox(message.replyTo())) payload.putArray("reply_to").add(message.replyTo());
            payload.put("subject", message.subject());
            if (message.text() != null) payload.put("text", message.text());
            payload.put("html", message.html());
            HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(timeout)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("Accept", "application/json")
                    .header("Accept-Encoding", "identity")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(payload))).build();
            return new Prepared(this, request);
        } catch (IOException | RuntimeException failure) {
            throw invalidMessage(Reason.BODY);
        }
    }

    /** Exactly one application-level attempt; even a failure response never triggers a retry or fallback. */
    public Result send(Prepared prepared) {
        if (prepared == null || prepared.owner != this) {
            throw new IllegalArgumentException("Prepared email does not belong to this transport.");
        }
        if (closed.get()) return Result.UNCERTAIN;
        CompletableFuture<HttpResponse<byte[]>> pending = null;
        try {
            pending = client.sendAsync(prepared.request, ignored -> new LimitedBody());
            HttpResponse<byte[]> response = pending.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
            if (response.statusCode() < 200 || response.statusCode() >= 300
                    || response.headers().firstValue("Content-Type")
                        .filter(value -> value.split(";", 2)[0].strip().equalsIgnoreCase("application/json")).isEmpty()
                    || response.headers().firstValue("Content-Encoding")
                        .filter(value -> !value.equalsIgnoreCase("identity")).isPresent()) {
                // 401/403: key or domain. 422: refused message. 429: over the plan. The body can repeat the address.
                LOG.warn("Resend did not accept an email: status={}.", response.statusCode());
                return Result.UNCERTAIN;
            }
            JsonNode root = JSON.readTree(response.body());
            JsonNode id = root == null || !root.isObject() ? null : root.get("id");
            return id != null && id.isTextual() && header(id.textValue()) && id.textValue().length() <= 256
                    ? Result.ACCEPTED : Result.UNCERTAIN;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return Result.UNCERTAIN;
        } catch (IOException | ExecutionException | TimeoutException | RuntimeException failure) {
            LOG.warn("Resend did not answer an email. Cause: {}", FailureCause.of(failure));
            return Result.UNCERTAIN;
        } finally {
            if (pending != null && !pending.isDone()) pending.cancel(true);
        }
    }

    public enum Result { ACCEPTED, UNCERTAIN }

    /** Which part of a message failed local validation; never carries the offending value. */
    public enum Reason { MESSAGE, SENDER, RECIPIENT, SUBJECT, BODY }

    public static final class InvalidMessageException extends IllegalArgumentException {
        private final transient Reason reason;
        public InvalidMessageException(Reason reason) {
            super("Email message is not valid.");
            this.reason = reason;
        }
        public Reason reason() { return reason; }
    }

    /** @param replyTo where the answers go, or null for the sender */
    public record Message(String from, String recipient, String subject, String text, String html, String replyTo) {
        public Message(String from, String recipient, String subject, String text, String html) {
            this(from, recipient, subject, text, html, null);
        }

        @Override public String toString() { return "ResendEmailMessage[redacted]"; }
    }

    public static final class Prepared {
        private final ResendEmailClient owner;
        private final HttpRequest request;
        private Prepared(ResendEmailClient owner, HttpRequest request) {
            this.owner = owner;
            this.request = request;
        }
        @Override public String toString() { return "PreparedResendEmail[redacted]"; }
    }

    /** True for exactly one plain mailbox (optionally with display name); no groups, lists or control chars. */
    static boolean isValidMailbox(String value) {
        if (!header(value)) return false;
        try {
            InternetAddress[] addresses = InternetAddress.parse(value, true);
            if (addresses.length != 1 || addresses[0].isGroup()) return false;
            addresses[0].validate();
            return true;
        } catch (AddressException invalid) {
            return false;
        }
    }

    private static boolean header(String value) {
        return value != null && !value.isBlank() && value.chars().noneMatch(Character::isISOControl);
    }

    private static InvalidMessageException invalidMessage(Reason reason) {
        return new InvalidMessageException(reason);
    }

    private static URI fixtureEndpoint(URI origin, Duration timeout) {
        if (origin == null || !"http".equals(origin.getScheme()) || !"127.0.0.1".equals(origin.getHost())
                || origin.getPort() <= 0 || origin.getPort() > 65535 || origin.getRawUserInfo() != null
                || origin.getRawQuery() != null || origin.getRawFragment() != null
                || !(origin.getRawPath().isEmpty() || origin.getRawPath().equals("/"))
                || timeout == null || timeout.isZero() || timeout.isNegative() || timeout.compareTo(TIMEOUT) > 0) {
            throw new IllegalArgumentException("Email transport fixture is not valid.");
        }
        return origin.resolve("/emails");
    }

    private static HttpClient httpClient(Duration timeout) {
        return HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(timeout.compareTo(Duration.ofSeconds(5)) < 0 ? timeout : Duration.ofSeconds(5))
                .version(HttpClient.Version.HTTP_1_1)
                .proxy(new ProxySelector() {
                    @Override public List<Proxy> select(URI uri) { return List.of(Proxy.NO_PROXY); }
                    @Override public void connectFailed(URI uri, SocketAddress address, IOException failure) { }
                }).build();
    }

    @Override public String toString() { return "ResendEmailClient[redacted]"; }
    @Override public void close() {
        if (closed.compareAndSet(false, true)) client.shutdownNow();
    }

    /** Bound response aggregation before JSON parsing; cancellation also covers slow or unbounded bodies. */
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
                    result.completeExceptionally(new IOException("Email response is not valid."));
                    return;
                }
                byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable failure) {
            result.completeExceptionally(new IOException("Email transport failed."));
        }
        @Override public void onComplete() { result.complete(bytes.toByteArray()); }
    }
}
