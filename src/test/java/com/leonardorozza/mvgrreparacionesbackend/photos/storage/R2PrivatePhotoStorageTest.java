package com.leonardorozza.mvgrreparacionesbackend.photos.storage;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static com.leonardorozza.mvgrreparacionesbackend.photos.storage.PrivatePhotoStorageException.Reason.*;
import static org.assertj.core.api.Assertions.*;

/** The storage against a controlled local server; the signature itself is covered by AwsSignatureV4Test. */
class R2PrivatePhotoStorageTest {
    private static final String ACCOUNT = "0123456789abcdef0123456789abcdef";
    private static final String BUCKET = "synthetic-photos";
    private static final String ACCESS_KEY = "synthetic0access0key";
    private static final String SECRET = "synthetic-private-secret";
    private static final String KEY = "ordenfix/private/opaque-key";
    private static final String ASSET = "0f8fad5bd9cb469fa16570867728950e";
    private static final String PATH = "/" + BUCKET + "/" + KEY;
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-22T10:00:00Z"), ZoneOffset.UTC);
    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aV1cAAAAASUVORK5CYII=");
    private final LinkedBlockingQueue<Reply> replies = new LinkedBlockingQueue<>();
    private final List<Observed> observed = new CopyOnWriteArrayList<>();
    private final List<Throwable> unexpected = new CopyOnWriteArrayList<>();
    private final List<CountDownLatch> releaseOnClose = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private ExecutorService executor;
    private URI origin;
    private R2PrivatePhotoStorage storage;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(executor);
        server.createContext("/", exchange -> {
            try {
                observed.add(new Observed(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                        exchange.getRequestHeaders(), exchange.getRequestBody().readAllBytes()));
                Reply reply = replies.poll();
                if (reply == null) throw new AssertionError("Unexpected request to the local provider fixture");
                reply.respond(exchange);
            } catch (IOException expectedAfterCancellation) {
                // Client cancellation closes a response stream in the bounds/timeout tests.
            } catch (Throwable failure) {
                unexpected.add(failure);
            } finally {
                exchange.close();
            }
        });
        server.start();
        origin = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        storage = client(Duration.ofSeconds(3));
    }

    @AfterEach
    void close() throws InterruptedException {
        releaseOnClose.forEach(CountDownLatch::countDown);
        storage.close();
        server.stop(0);
        executor.shutdown();
        boolean terminated = executor.awaitTermination(3, TimeUnit.SECONDS);
        if (!terminated) {
            executor.shutdownNow();
            terminated = executor.awaitTermination(3, TimeUnit.SECONDS);
        }
        assertThat(terminated).isTrue();
        assertThat(unexpected).isEmpty();
    }

    @Test
    void uploadsTheExactBytesOnceUnderTheirOwnIdentity() {
        status(200);
        byte[] input = PNG.clone();
        var stored = storage.upload(KEY, "image/png", input);
        assertThat(input).containsExactly(PNG);
        assertThat(stored.assetId()).matches("[0-9a-f]{32}");
        assertThat(stored).isEqualTo(new PrivatePhotoStorage.StoredAsset(stored.assetId(), KEY, "image/png",
                PNG.length, Long.toString(CLOCK.millis())));
        assertThat(observed).hasSize(1);
        Observed request = observed.getFirst();
        assertThat(request.method()).isEqualTo("PUT");
        assertThat(request.uri()).isEqualTo(PATH);
        assertThat(request.body()).containsExactly(PNG);
        assertThat(request.header("Content-Type")).isEqualTo("image/png");
        assertThat(request.header("If-None-Match")).isEqualTo("*");
        assertThat(request.header("x-amz-meta-asset")).isEqualTo(stored.assetId());
        assertThat(request.header("x-amz-meta-uploaded")).isEqualTo(stored.version());
        assertThat(request.header("x-amz-date")).isEqualTo("20261222T100000Z");
        assertThat(request.header("Authorization"))
                .startsWith("AWS4-HMAC-SHA256 Credential=" + ACCESS_KEY + "/20261222/auto/s3/aws4_request, ")
                .contains("SignedHeaders=content-type;host;if-none-match;x-amz-content-sha256;x-amz-date;x-amz-meta-asset;x-amz-meta-uploaded, ")
                .doesNotContain(SECRET);
    }

    @Test
    void twoUploadsNeverShareAnIdentity() {
        status(200);
        status(200);
        assertThat(storage.upload(KEY, "image/png", PNG).assetId())
                .isNotEqualTo(storage.upload(KEY + "-2", "image/png", PNG).assetId());
    }

    @Test
    void aRetryReturnsTheStoredPhotoInsteadOfReplacingIt() {
        status(412);
        stored(ASSET, "23", "image/png");
        assertThat(storage.upload(KEY, "image/png", PNG)).isEqualTo(asset());
        assertThat(observed).extracting(Observed::method).containsExactly("PUT", "HEAD");
    }

    @Test
    void aRetryRefusesAStoredPhotoOfAnotherTypeOrSize() {
        status(412);
        stored(ASSET, "23", "image/jpeg");
        safe(INVALID_ASSET, () -> storage.upload(KEY, "image/png", PNG));
        status(412);
        stored(ASSET, "23", "image/png");
        safe(INVALID_ASSET, () -> storage.upload(KEY, "image/png", Arrays.copyOf(PNG, PNG.length + 1)));
    }

    @ParameterizedTest
    @ValueSource(ints = {201, 204, 400, 403, 404, 409, 500, 503})
    void anyOtherUploadAnswerIsAFailure(int status) {
        status(status);
        safe(UNAVAILABLE, () -> storage.upload(KEY, "image/png", PNG));
    }

    @Test
    void findsTheStoredIdentity() {
        stored(ASSET, "23", "image/png");
        assertThat(storage.find(KEY)).contains(asset());
        assertThat(observed).extracting(Observed::method, Observed::uri).containsExactly(tuple("HEAD", PATH));
    }

    @Test
    void anObjectIsAbsentOnlyWhenTheProviderNamesTheKey() {
        status(404);
        error(404, "NoSuchKey");
        assertThat(storage.find(KEY)).isEmpty();
        assertThat(observed).extracting(Observed::method).containsExactly("HEAD", "GET");
    }

    @ParameterizedTest
    @ValueSource(strings = {"NoSuchBucket", "AccessDenied", ""})
    void aMissingBucketNeverLooksLikeAMissingPhoto(String code) {
        status(404);
        error(404, code);
        safe(UNAVAILABLE, () -> storage.find(KEY));
        error(404, code);
        safe(UNAVAILABLE, () -> storage.read(asset(), PNG.length));
    }

    @ParameterizedTest
    @ValueSource(ints = {204, 301, 400, 403, 500, 503})
    void aLookupFailureIsNotAnAbsence(int status) {
        status(status);
        safe(UNAVAILABLE, () -> storage.find(KEY));
        assertThat(observed).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"no-asset", "bad-asset", "no-version", "bad-version", "webp", "empty", "oversized"})
    void rejectsAnObjectThisApplicationDidNotStore(String problem) {
        replies.add(exchange -> {
            object(exchange, problem.equals("bad-asset") ? "../foreign" : ASSET,
                    problem.equals("bad-version") ? "v1" : "23", problem.equals("webp") ? "image/webp" : "image/png");
            if (problem.equals("no-asset")) exchange.getResponseHeaders().remove("x-amz-meta-asset");
            if (problem.equals("no-version")) exchange.getResponseHeaders().remove("x-amz-meta-uploaded");
            exchange.getResponseHeaders().set("Content-Length",
                    problem.equals("empty") ? "0" : problem.equals("oversized") ? "8000001" : "" + PNG.length);
            exchange.sendResponseHeaders(200, -1);
        });
        safe(INVALID_ASSET, () -> storage.find(KEY));
    }

    @Test
    void readsTheOriginalBytesInOneRequest() {
        content(ASSET, "23", "image/png", PNG);
        assertThat(storage.read(asset(), PNG.length)).containsExactly(PNG);
        assertThat(observed).extracting(Observed::method, Observed::uri).containsExactly(tuple("GET", PATH));
    }

    @Test
    void aMissingPhotoIsReportedAsMissing() {
        error(404, "NoSuchKey");
        safe(MISSING, () -> storage.read(asset(), PNG.length));
    }

    @Test
    void refusesBytesOfAnotherIdentityTypeOrSize() {
        content("another", "23", "image/png", PNG);
        safe(INVALID_ASSET, () -> storage.read(asset(), PNG.length));
        content(ASSET, "24", "image/png", PNG);
        safe(INVALID_ASSET, () -> storage.read(asset(), PNG.length));
        content(ASSET, "23", "image/jpeg", PNG);
        safe(INVALID_ASSET, () -> storage.read(asset(), PNG.length));
        content(ASSET, "23", "image/png", Arrays.copyOf(PNG, PNG.length + 1));
        safe(INVALID_ASSET, () -> storage.read(asset(), PNG.length));
        content(ASSET, "23", "image/png", new byte[100_000]);
        safe(UNAVAILABLE, () -> storage.read(asset(), PNG.length));
    }

    @Test
    void refusesACompressedAnswer() {
        replies.add(exchange -> {
            object(exchange, ASSET, "23", "image/png");
            exchange.getResponseHeaders().set("Content-Encoding", "gzip");
            exchange.sendResponseHeaders(200, PNG.length);
            exchange.getResponseBody().write(PNG);
        });
        safe(UNAVAILABLE, () -> storage.read(asset(), PNG.length));
    }

    @Test
    void deletesTheIdentityAndConfirmsItsAbsence() {
        stored(ASSET, "23", "image/png");
        status(204);
        status(404);
        error(404, "NoSuchKey");
        storage.delete(KEY, ASSET);
        assertThat(observed).extracting(Observed::method, Observed::uri).containsExactly(
                tuple("HEAD", PATH), tuple("DELETE", PATH), tuple("HEAD", PATH), tuple("GET", PATH));
    }

    @Test
    void anAlreadyDeletedPhotoNeedsNoDeletion() {
        status(404);
        error(404, "NoSuchKey");
        storage.delete(KEY, ASSET);
        assertThat(observed).extracting(Observed::method).containsExactly("HEAD", "GET");
    }

    @Test
    void neverDeletesAnotherPhotoUnderTheSameKey() {
        stored("another", "24", "image/png");
        storage.delete(KEY, ASSET);
        assertThat(observed).extracting(Observed::method).containsExactly("HEAD");
    }

    @Test
    void aDeletionIsNotDoneWhileThePhotoIsStillThereOrTheAnswerIsAnError() {
        stored(ASSET, "23", "image/png");
        status(204);
        stored(ASSET, "23", "image/png");
        safe(UNAVAILABLE, () -> storage.delete(KEY, ASSET));
        stored(ASSET, "23", "image/png");
        status(403);
        safe(UNAVAILABLE, () -> storage.delete(KEY, ASSET));
    }

    @Test
    void neverFollowsRedirectsOrForwardsCredentialsToTheirTargets() {
        replies.add(exchange -> {
            exchange.getResponseHeaders().add("Location", origin + "/must-not-follow");
            exchange.sendResponseHeaders(302, -1);
        });
        safe(UNAVAILABLE, () -> storage.find(KEY));
        assertThat(observed).hasSize(1);
    }

    @Test
    void timeoutIncludesABodyStalledAfterSuccessfulHeaders() throws Exception {
        storage.close();
        storage = client(Duration.ofSeconds(1));
        CountDownLatch headersSent = new CountDownLatch(1), release = new CountDownLatch(1);
        releaseOnClose.add(release);
        replies.add(exchange -> {
            object(exchange, ASSET, "23", "image/png");
            exchange.sendResponseHeaders(200, PNG.length);
            exchange.getResponseBody().write(PNG, 0, 1);
            exchange.getResponseBody().flush();
            headersSent.countDown();
            release.await(3, TimeUnit.SECONDS);
        });
        long started = System.nanoTime();
        safe(UNAVAILABLE, () -> storage.read(asset(), PNG.length));
        assertThat(headersSent.await(1, TimeUnit.SECONDS)).isTrue();
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(2800));
    }

    @Test
    void cancellationRestoresTheCallingThreadsInterruptFlag() throws Exception {
        CountDownLatch received = new CountDownLatch(1), release = new CountDownLatch(1);
        releaseOnClose.add(release);
        replies.add(exchange -> {
            received.countDown();
            release.await(3, TimeUnit.SECONDS);
        });
        AtomicReference<Throwable> result = new AtomicReference<>();
        AtomicReference<Boolean> interrupted = new AtomicReference<>(false);
        Thread caller = Thread.ofPlatform().start(() -> {
            try { storage.find(KEY); }
            catch (Throwable failure) { result.set(failure); interrupted.set(Thread.currentThread().isInterrupted()); }
        });
        try {
            assertThat(received.await(2, TimeUnit.SECONDS)).isTrue();
            caller.interrupt();
            caller.join(2000);
            assertThat(caller.isAlive()).isFalse();
            assertThat(result.get()).isInstanceOf(PrivatePhotoStorageException.class);
            assertThat(((PrivatePhotoStorageException) result.get()).reason()).isEqualTo(UNAVAILABLE);
            assertThat(interrupted.get()).isTrue();
        } finally {
            release.countDown();
            caller.interrupt();
            caller.join(2000);
        }
    }

    @Test
    void invalidInputsAndClosedStorageCannotBorrowTheTransport() {
        for (String key : List.of("", "../foreign", "a//b", "/root", "https://foreign.invalid", "a?b", "a".repeat(201))) {
            safe(INVALID_ASSET, () -> storage.find(key));
        }
        safe(INVALID_ASSET, () -> storage.upload(KEY, "image/webp", PNG));
        safe(INVALID_ASSET, () -> storage.upload(KEY, "image/png", new byte[0]));
        safe(INVALID_ASSET, () -> storage.upload(KEY, "image/png", new byte[8_000_001]));
        safe(INVALID_ASSET, () -> storage.read(asset(), PNG.length - 1));
        safe(INVALID_ASSET, () -> storage.read(asset(), 8_000_001));
        safe(INVALID_ASSET, () -> storage.delete(KEY, "../foreign"));
        storage.close();
        storage.close();
        safe(UNAVAILABLE, () -> storage.find(KEY));
        assertThat(observed).isEmpty();
        assertThat(storage.toString()).isEqualTo("R2PrivatePhotoStorage[redacted]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://127.0.0.1:1234", "http://localhost:1234", "http://127.0.0.1", "http://127.0.0.1:1234/path", "http://user@127.0.0.1:1234", "http://127.0.0.1:1234?query", "http://127.0.0.1:1234#fragment", "https://foreign.invalid"})
    void endpointSeamCannotAuthorizeAnArbitraryAddress(String url) {
        assertThatThrownBy(() -> new R2PrivatePhotoStorage(ACCOUNT, BUCKET, ACCESS_KEY, SECRET, URI.create(url), Duration.ofSeconds(1), CLOCK))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("La configuración de almacenamiento privado no es válida.").hasNoCause();
    }

    private R2PrivatePhotoStorage client(Duration timeout) {
        return new R2PrivatePhotoStorage(ACCOUNT, BUCKET, ACCESS_KEY, SECRET, origin, timeout, CLOCK);
    }

    private static PrivatePhotoStorage.StoredAsset asset() { return new PrivatePhotoStorage.StoredAsset(ASSET, KEY, "image/png", PNG.length, "23"); }
    private static void object(HttpExchange exchange, String asset, String version, String type) {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.getResponseHeaders().set("x-amz-meta-asset", asset);
        exchange.getResponseHeaders().set("x-amz-meta-uploaded", version);
    }
    private void status(int status) { replies.add(exchange -> exchange.sendResponseHeaders(status, -1)); }
    private void stored(String asset, String version, String type) {
        replies.add(exchange -> {
            object(exchange, asset, version, type);
            exchange.getResponseHeaders().set("Content-Length", "" + PNG.length);
            exchange.sendResponseHeaders(200, -1);
        });
    }
    private void content(String asset, String version, String type, byte[] body) {
        replies.add(exchange -> {
            object(exchange, asset, version, type);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        });
    }
    private void error(int status, String code) {
        byte[] body = ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Error><Code>" + code + "</Code><Message>x</Message></Error>")
                .getBytes(StandardCharsets.UTF_8);
        replies.add(exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/xml");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
        });
    }
    private static void safe(PrivatePhotoStorageException.Reason reason, ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(PrivatePhotoStorageException.class, error -> {
            assertThat(error.reason()).isEqualTo(reason);
            assertThat(error.getMessage()).isEqualTo("No se pudo completar la operación de almacenamiento privado.");
            assertThat(error.getCause()).isNull();
            assertThat(error.getSuppressed()).isEmpty();
        });
    }
    private record Observed(String method, String uri, Headers headers, byte[] body) {
        String header(String name) { return headers.getFirst(name); }
    }
    @FunctionalInterface private interface Reply { void respond(HttpExchange exchange) throws Exception; }
}
