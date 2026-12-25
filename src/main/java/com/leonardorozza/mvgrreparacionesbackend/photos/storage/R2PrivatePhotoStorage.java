package com.leonardorozza.mvgrreparacionesbackend.photos.storage;

import com.leonardorozza.mvgrreparacionesbackend.observability.HiddenFailure;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.IOException;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

import static com.leonardorozza.mvgrreparacionesbackend.photos.storage.PrivatePhotoStorageException.Reason.*;

/**
 * Cloudflare R2 through its S3 API, server to server only. The bucket stays private: no provider URL, signature or
 * response body ever becomes application data.
 */
public final class R2PrivatePhotoStorage implements PrivatePhotoStorage, AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(R2PrivatePhotoStorage.class);
    static final int MAX_BYTES = 8_000_000;
    private static final int MAX_ERROR = 16_384;
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    /** Identity written with each upload. R2 has no object versions, and an ETag repeats for equal bytes. */
    private static final String ASSET = "x-amz-meta-asset";
    private static final String UPLOADED = "x-amz-meta-uploaded";
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_-]+(?:/[A-Za-z0-9_-]+)*");
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final Pattern VERSION = Pattern.compile("[1-9][0-9]{0,18}");
    private static final Pattern ACCOUNT = Pattern.compile("[0-9a-f]{32}");
    private static final Pattern BUCKET = Pattern.compile("[a-z0-9][a-z0-9-]{1,61}[a-z0-9]");
    private static final Pattern SECRET = Pattern.compile("[!-~]{1,256}");
    private static final byte[] EMPTY = new byte[0];
    private final HttpClient client;
    private final URI origin;
    private final String bucket;
    private final AwsSignatureV4 signature;
    private final Clock clock;
    private final Duration timeout;
    private final AtomicBoolean closed = new AtomicBoolean();

    R2PrivatePhotoStorage(String accountId, String bucket, String accessKeyId, String secret) {
        this(accountId, bucket, accessKeyId, secret, null, TIMEOUT, Clock.systemUTC(), false);
    }

    /** Local transport fixture only; production offers no configurable endpoint or redirect policy. */
    R2PrivatePhotoStorage(String accountId, String bucket, String accessKeyId, String secret,
                          URI loopback, Duration timeout, Clock clock) {
        this(accountId, bucket, accessKeyId, secret, loopback, timeout, clock, true);
    }

    private R2PrivatePhotoStorage(String accountId, String bucket, String accessKeyId, String secret,
                                  URI loopback, Duration timeout, Clock clock, boolean local) {
        if (!matches(ACCOUNT, accountId) || !matches(BUCKET, bucket) || !matches(ID, accessKeyId)
                || !matches(SECRET, secret) || timeout == null || timeout.isZero() || timeout.isNegative()
                || timeout.compareTo(TIMEOUT) > 0 || clock == null || (local && !isLoopback(loopback))) {
            throw new IllegalArgumentException("La configuración de almacenamiento privado no es válida.");
        }
        this.origin = local ? loopback : URI.create("https://" + accountId + ".r2.cloudflarestorage.com");
        this.bucket = bucket;
        this.signature = new AwsSignatureV4(accessKeyId, secret, "auto");
        this.clock = clock;
        this.timeout = timeout;
        this.client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(timeout.compareTo(Duration.ofSeconds(5)) < 0 ? timeout : Duration.ofSeconds(5))
                .version(HttpClient.Version.HTTP_1_1)
                .proxy(new ProxySelector() {
                    @Override public List<Proxy> select(URI uri) { return List.of(Proxy.NO_PROXY); }
                    @Override public void connectFailed(URI uri, SocketAddress address, IOException failure) { }
                }).build();
    }

    private static boolean isLoopback(URI origin) {
        return origin != null && "http".equals(origin.getScheme()) && "127.0.0.1".equals(origin.getHost())
                && origin.getPort() > 0 && origin.getPort() <= 65535 && origin.getRawUserInfo() == null
                && origin.getRawQuery() == null && origin.getRawFragment() == null && origin.getRawPath().isEmpty();
    }

    @Override
    public StoredAsset upload(String objectKey, String mimeType, byte[] content) {
        Deadline deadline = deadline();
        key(objectKey);
        mime(mimeType);
        if (content == null || content.length == 0 || content.length > MAX_BYTES) throw failure(INVALID_ASSET);
        var uploaded = new StoredAsset(UUID.randomUUID().toString().replace("-", ""), objectKey, mimeType,
                content.length, Long.toString(clock.millis()));
        byte[] owned = content.clone();
        try {
            // R2 evaluates If-None-Match with the write itself: a retry can never replace a stored photo.
            int status = send(request("PUT", objectKey, owned, Map.of("content-type", mimeType, "if-none-match", "*",
                    ASSET, uploaded.assetId(), UPLOADED, uploaded.version()), deadline), MAX_ERROR, deadline).statusCode();
            if (status == 200) return uploaded;
            if (status != 412) throw failure(UNAVAILABLE);
        } finally {
            Arrays.fill(owned, (byte) 0);
        }
        // An earlier attempt already stored this key. The business finalizer separately reads the
        // original and verifies its SHA-256 before association.
        StoredAsset existing = find(objectKey, deadline).orElseThrow(() -> failure(UNAVAILABLE));
        if (!existing.mimeType().equals(mimeType) || existing.bytes() != content.length) throw failure(INVALID_ASSET);
        return existing;
    }

    @Override
    public Optional<StoredAsset> find(String objectKey) {
        return find(objectKey, deadline());
    }

    private Optional<StoredAsset> find(String objectKey, Deadline deadline) {
        key(objectKey);
        HttpResponse<byte[]> response = send(request("HEAD", objectKey, EMPTY, Map.of(), deadline), MAX_ERROR, deadline);
        if (response.statusCode() == 200) {
            return Optional.of(asset(response, objectKey,
                    response.headers().firstValueAsLong("Content-Length").orElse(-1)));
        }
        if (response.statusCode() != 404) throw failure(UNAVAILABLE);
        // HEAD carries no error body, and a missing bucket is also a 404.
        if (!isMissingKey(send(request("GET", objectKey, EMPTY, Map.of(), deadline), MAX_ERROR, deadline))) {
            throw failure(UNAVAILABLE);
        }
        return Optional.empty();
    }

    @Override
    public byte[] read(StoredAsset expected, int maxBytes) {
        Deadline deadline = deadline();
        valid(expected);
        if (maxBytes < 1 || maxBytes > MAX_BYTES || expected.bytes() > maxBytes) throw failure(INVALID_ASSET);
        HttpResponse<byte[]> response = send(request("GET", expected.objectKey(), EMPTY, Map.of(), deadline),
                Math.max(maxBytes, MAX_ERROR), deadline);
        if (response.statusCode() != 200) throw failure(isMissingKey(response) ? MISSING : UNAVAILABLE);
        byte[] result = response.body();
        try {
            if (!asset(response, expected.objectKey(), result.length).equals(expected)) throw failure(INVALID_ASSET);
            return result;
        } catch (RuntimeException | Error failure) {
            Arrays.fill(result, (byte) 0);
            throw failure;
        }
    }

    @Override
    public void delete(String objectKey, String assetId) {
        Deadline deadline = deadline();
        key(objectKey);
        id(assetId);
        // R2 has no conditional delete. Keys are random and never overwritten, so the identity
        // checked here can only disappear, not change, before the DELETE.
        Optional<StoredAsset> existing = find(objectKey, deadline);
        if (existing.isEmpty() || !existing.get().assetId().equals(assetId)) return;
        int status = send(request("DELETE", objectKey, EMPTY, Map.of(), deadline), MAX_ERROR, deadline).statusCode();
        if (status != 204 && status != 200) throw failure(UNAVAILABLE);
        // The lookup, rather than the acknowledgment, establishes absence.
        if (find(objectKey, deadline).isPresent()) throw failure(UNAVAILABLE);
    }

    private static StoredAsset asset(HttpResponse<?> response, String objectKey, long bytes) {
        var asset = new StoredAsset(header(response, ASSET), objectKey, header(response, "Content-Type"), bytes,
                header(response, UPLOADED));
        valid(asset);
        return asset;
    }

    private static String header(HttpResponse<?> response, String name) {
        List<String> values = response.headers().allValues(name);
        if (values.size() != 1) throw failure(INVALID_ASSET);
        return values.getFirst();
    }

    private static boolean isMissingKey(HttpResponse<byte[]> response) {
        return response.statusCode() == 404
                && new String(response.body(), StandardCharsets.UTF_8).contains("<Code>NoSuchKey</Code>");
    }

    private HttpRequest request(String method, String objectKey, byte[] body, Map<String, String> extra, Deadline deadline) {
        String path = "/" + bucket + "/" + objectKey;
        String payload = AwsSignatureV4.sha256(body);
        Instant now = clock.instant();
        var headers = new TreeMap<>(extra);
        headers.put("x-amz-content-sha256", payload);
        headers.put("x-amz-date", AwsSignatureV4.timestamp(now));
        HttpRequest.Builder request = HttpRequest.newBuilder(origin.resolve(path))
                .timeout(Duration.ofNanos(deadline.remaining())).header("Accept-Encoding", "identity");
        headers.forEach(request::header);
        // The client writes Host itself; it still belongs to the signature.
        headers.put("host", origin.getRawAuthority());
        return request.header("Authorization", signature.authorization(method, path, headers, payload, now))
                .method(method, body.length == 0 ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofByteArray(body)).build();
    }

    private HttpResponse<byte[]> send(HttpRequest request, int limit, Deadline deadline) {
        CompletableFuture<HttpResponse<byte[]>> pending = null;
        try {
            pending = client.sendAsync(request, info -> new LimitedBody(limit,
                    info.headers().firstValueAsLong("Content-Length").orElse(-1)));
            HttpResponse<byte[]> response = pending.get(deadline.remaining(), TimeUnit.NANOSECONDS);
            deadline.remaining();
            if (response.headers().firstValue("Content-Encoding").filter(v -> !v.equalsIgnoreCase("identity")).isPresent()) {
                throw failure(UNAVAILABLE);
            }
            // 403: the key or the clock. 404 and 412 are ordinary answers of these operations.
            if (response.statusCode() >= 300 && response.statusCode() != 404 && response.statusCode() != 412) {
                LOG.warn("R2 rechazó una operación {} (status={}).", request.method(), response.statusCode());
            }
            return response;
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw failure(UNAVAILABLE);
        } catch (ExecutionException | TimeoutException | RuntimeException failure) {
            HiddenFailure.note("Consultar R2", failure);
            throw failure(UNAVAILABLE);
        } finally {
            if (pending != null && !pending.isDone()) pending.cancel(true);
        }
    }

    private Deadline deadline() {
        if (closed.get()) throw failure(UNAVAILABLE);
        return new Deadline(timeout.toNanos());
    }

    private static void valid(StoredAsset asset) {
        if (asset == null) throw failure(INVALID_ASSET);
        key(asset.objectKey());
        id(asset.assetId());
        mime(asset.mimeType());
        if (asset.bytes() < 1 || asset.bytes() > MAX_BYTES || !matches(VERSION, asset.version())) throw failure(INVALID_ASSET);
    }

    private static void key(String value) {
        if (!matches(KEY, value) || value.length() > 200) throw failure(INVALID_ASSET);
    }

    private static void id(String value) {
        if (!matches(ID, value)) throw failure(INVALID_ASSET);
    }

    private static void mime(String value) {
        if (!"image/jpeg".equals(value) && !"image/png".equals(value)) throw failure(INVALID_ASSET);
    }

    private static boolean matches(Pattern pattern, String value) {
        return value != null && pattern.matcher(value).matches();
    }

    private static PrivatePhotoStorageException failure(PrivatePhotoStorageException.Reason reason) {
        return new PrivatePhotoStorageException(reason);
    }

    @Override public String toString() { return "R2PrivatePhotoStorage[redacted]"; }

    @Override public void close() {
        if (closed.compareAndSet(false, true)) client.shutdownNow();
    }

    private static final class Deadline {
        private final long started = System.nanoTime();
        private final long nanos;
        private Deadline(long nanos) { this.nanos = nanos; }
        private long remaining() {
            long result = nanos - (System.nanoTime() - started);
            if (result <= 0) throw failure(UNAVAILABLE);
            return result;
        }
    }

    /** Bounded aggregation; cancellation prevents an unbounded or stalled response from accumulating. */
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final int limit;
        private final long declared;
        /** Reserved with the first bytes and at its exact size: a growing buffer took three times the photo. */
        private byte[] bytes = EMPTY;
        private int size;
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private Flow.Subscription subscription;
        private LimitedBody(int limit, long declared) { this.limit = limit; this.declared = declared; }
        @Override public CompletionStage<byte[]> getBody() { return result; }
        @Override public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            subscription.request(1);
        }
        @Override public void onNext(List<ByteBuffer> buffers) {
            if (result.isDone()) return;
            for (ByteBuffer buffer : buffers) {
                int count = buffer.remaining();
                if (count > limit - size) {
                    subscription.cancel();
                    result.completeExceptionally(failure(UNAVAILABLE));
                    return;
                }
                if (count > bytes.length - size) {
                    boolean exact = declared >= size + count && declared <= limit;
                    bytes = Arrays.copyOf(bytes, exact ? (int) declared : Math.min(limit, 2 * (size + count)));
                }
                buffer.get(bytes, size, count);
                size += count;
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable error) { result.completeExceptionally(failure(UNAVAILABLE)); }
        @Override public void onComplete() { result.complete(size == bytes.length ? bytes : Arrays.copyOf(bytes, size)); }
    }
}
