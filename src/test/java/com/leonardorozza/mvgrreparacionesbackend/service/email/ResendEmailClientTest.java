package com.leonardorozza.mvgrreparacionesbackend.service.email;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static com.leonardorozza.mvgrreparacionesbackend.service.email.ResendEmailClient.Result.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Real JDK transport to owned loopback fixtures only; no provider account is used. */
class ResendEmailClientTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String KEY = "re_synthetic_private_key";
    private static final String FROM = "OrdenFix <sender@synthetic.invalid>";
    private static final String TO = "recipient@synthetic.invalid";
    private static final String SUBJECT = "Verificación para José — \"OrdenFix\"";
    private static final String TEXT = "Hola José.\r\nhttps://synthetic.invalid/?token=private-token";
    private static final String HTML = "<p>Hola José &amp; Ana.</p>\n<a href=\"https://synthetic.invalid/?token=private-token\">Continuar</a>";
    private final LinkedBlockingQueue<Reply> replies = new LinkedBlockingQueue<>();
    private final List<Observed> observed = new CopyOnWriteArrayList<>();
    private final List<Throwable> failures = new CopyOnWriteArrayList<>();
    private final List<ResendEmailClient> clients = new ArrayList<>();
    private final CountDownLatch release = new CountDownLatch(1);
    private HttpServer server;
    private ExecutorService executor;
    private URI origin;

    @BeforeEach void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(executor);
        server.createContext("/", exchange -> {
            try {
                observed.add(new Observed(exchange.getRequestMethod(), exchange.getRequestURI(),
                        exchange.getRequestHeaders().getFirst("Authorization"),
                        exchange.getRequestHeaders().getFirst("Content-Type"),
                        exchange.getRequestBody().readAllBytes()));
                Reply reply = replies.poll();
                if (reply == null) throw new AssertionError("Unexpected local HTTP request");
                reply.respond(exchange);
            } catch (IOException expectedAfterCancellation) {
                // The bounds and timeout cases deliberately cancel the response.
            } catch (Throwable failure) {
                failures.add(failure);
            } finally {
                exchange.close();
            }
        });
        server.start();
        origin = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach void close() throws InterruptedException {
        Thread.interrupted();
        release.countDown();
        clients.forEach(ResendEmailClient::close);
        server.stop(0);
        executor.shutdownNow();
        assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        assertThat(failures).isEmpty();
    }

    @Test void preparationIsLocalAndSendingPreservesUnicodeAlternativesAndBearerAuthentication() throws Exception {
        ResendEmailClient client = client(Duration.ofSeconds(3));
        ResendEmailClient.Prepared prepared = client.prepare(message());
        assertThat(observed).isEmpty();
        reply(200, "{\"id\":\"accepted-synthetic-email\"}");

        assertThat(client.send(prepared)).isEqualTo(ACCEPTED);

        assertThat(observed).hasSize(1);
        Observed request = observed.getFirst();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.uri().toString()).isEqualTo("/emails");
        assertThat(request.authorization()).isEqualTo("Bearer " + KEY);
        assertThat(request.contentType()).startsWith("application/json");
        JsonNode body = JSON.readTree(request.body());
        assertThat(body.size()).isEqualTo(5);
        assertThat(body.get("from").textValue()).isEqualTo(FROM);
        assertThat(body.get("to").size()).isEqualTo(1);
        assertThat(body.get("to").get(0).textValue()).isEqualTo(TO);
        assertThat(body.get("subject").textValue()).isEqualTo(SUBJECT);
        assertThat(body.get("text").textValue()).isEqualTo(TEXT);
        assertThat(body.get("html").textValue()).isEqualTo(HTML);
    }

    @Test void htmlOnlyMessagesDoNotInventAnEmptyPlainTextAlternative() throws Exception {
        ResendEmailClient client = client(Duration.ofSeconds(3));
        reply(201, "{\"id\":\"accepted-html-only\"}");
        assertThat(client.send(client.prepare(new ResendEmailClient.Message(FROM, TO, SUBJECT, null, HTML))))
                .isEqualTo(ACCEPTED);
        assertThat(JSON.readTree(observed.getFirst().body()).has("text")).isFalse();
    }

    @Test void repliesGoToTheAddressTheMessageNames() throws Exception {
        ResendEmailClient client = client(Duration.ofSeconds(3));
        reply(200, "{\"id\":\"accepted-with-reply\"}");
        assertThat(client.send(client.prepare(new ResendEmailClient.Message(FROM, TO, SUBJECT, TEXT, HTML, "ana@synthetic.invalid"))))
                .isEqualTo(ACCEPTED);
        JsonNode body = JSON.readTree(observed.getFirst().body());
        assertThat(body.path("reply_to").size()).isEqualTo(1);
        assertThat(body.path("reply_to").path(0).textValue()).isEqualTo("ana@synthetic.invalid");
        assertThat(body.get("to").get(0).textValue()).isEqualTo(TO);
    }

    /** Losing the email is worse than losing the shortcut to answer it. */
    @ParameterizedTest @NullAndEmptySource
    @ValueSource(strings = {"invalid@@synthetic.invalid", "a@synthetic.invalid, b@synthetic.invalid", "a@synthetic.invalid\r\nBcc: b@synthetic.invalid"})
    void anUnusableReplyAddressIsLeftOutAndTheEmailStillLeaves(String replyTo) throws Exception {
        ResendEmailClient client = client(Duration.ofSeconds(3));
        reply(200, "{\"id\":\"accepted-without-reply\"}");
        assertThat(client.send(client.prepare(new ResendEmailClient.Message(FROM, TO, SUBJECT, TEXT, HTML, replyTo))))
                .isEqualTo(ACCEPTED);
        assertThat(JSON.readTree(observed.getFirst().body()).has("reply_to")).isFalse();
    }

    @ParameterizedTest @NullAndEmptySource @ValueSource(strings = {" ", "re_bad\r\nsecret", "re_bad key"})
    void missingOrInvalidKeyDoesNotBreakConstructionButPreparationFailsWithoutIo(String key) {
        ResendEmailClient client = new ResendEmailClient(key);
        clients.add(client);
        assertThatThrownBy(() -> client.prepare(message())).isInstanceOf(IllegalStateException.class)
                .hasMessage("Email transport is not configured.").hasNoCause();
        assertThat(observed).isEmpty();
    }

    @ParameterizedTest @ValueSource(strings = {"from", "recipient", "multiple", "subject", "html", "group", "control"})
    void invalidMessagesFailBeforeTransportWithoutSensitiveErrorDetails(String problem) {
        ResendEmailClient client = client(Duration.ofSeconds(3));
        String from = problem.equals("from") ? "invalid@@synthetic.invalid" : FROM;
        String to = switch (problem) {
            case "recipient" -> "invalid@@synthetic.invalid";
            case "multiple" -> TO + ", second@synthetic.invalid";
            case "group" -> "Team:recipient@synthetic.invalid;";
            case "control" -> TO + "\r\nBcc: secret@synthetic.invalid";
            default -> TO;
        };
        String subject = problem.equals("subject") ? "private-token\nInjected: value" : SUBJECT;
        String html = problem.equals("html") ? " " : HTML;
        assertThatThrownBy(() -> client.prepare(new ResendEmailClient.Message(from, to, subject, TEXT, html)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Email message is not valid.").hasNoCause();
        assertThat(observed).isEmpty();
    }

    @ParameterizedTest @CsvSource({"from,SENDER", "quotedFrom,SENDER", "recipient,RECIPIENT", "multiple,RECIPIENT",
            "subject,SUBJECT", "html,BODY", "nullHtml,BODY"})
    void invalidMessagesReportWhichPartIsInvalidWithoutItsValue(String problem, ResendEmailClient.Reason expected) {
        ResendEmailClient client = client(Duration.ofSeconds(3));
        String from = switch (problem) {
            case "from" -> "invalid@@synthetic.invalid";
            case "quotedFrom" -> "\"OrdenFix <sender@synthetic.invalid>\"";
            default -> FROM;
        };
        String to = problem.equals("recipient") ? "invalid@@synthetic.invalid"
                : problem.equals("multiple") ? TO + ", second@synthetic.invalid" : TO;
        String subject = problem.equals("subject") ? "private-token\nInjected: value" : SUBJECT;
        String html = problem.equals("html") ? " " : problem.equals("nullHtml") ? null : HTML;
        assertThatThrownBy(() -> client.prepare(new ResendEmailClient.Message(from, to, subject, TEXT, html)))
                .isInstanceOfSatisfying(ResendEmailClient.InvalidMessageException.class,
                        failure -> assertThat(failure.reason()).isEqualTo(expected))
                .hasMessage("Email message is not valid.");
    }

    @Test void aMissingMessageIsReportedAsMessageNotBody() {
        ResendEmailClient client = client(Duration.ofSeconds(3));
        assertThatThrownBy(() -> client.prepare(null))
                .isInstanceOfSatisfying(ResendEmailClient.InvalidMessageException.class,
                        failure -> assertThat(failure.reason()).isEqualTo(ResendEmailClient.Reason.MESSAGE));
    }

    @Test void nullMessagesAndForeignPreparedRequestsCannotReachTheNetwork() {
        ResendEmailClient client = client(Duration.ofSeconds(3));
        ResendEmailClient other = client(Duration.ofSeconds(3));
        assertThatThrownBy(() -> client.prepare(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.send(other.prepare(message()))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Prepared email does not belong to this transport.").hasNoCause();
        assertThatThrownBy(() -> client.send(null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(observed).isEmpty();
    }

    @ParameterizedTest @ValueSource(strings = {"{}", "{\"id\":\"\"}", "{\"id\":\" \"}", "{\"id\":7}",
            "[]", "not-json", "{\"id\":\"first\",\"id\":\"second\"}", "{\"id\":\"ok\"}{}"})
    void incompleteOrMalformedAcceptanceIsUncertainAndNeverRetried(String body) {
        ResendEmailClient client = client(Duration.ofSeconds(3));
        reply(200, body);
        assertThat(client.send(client.prepare(message()))).isEqualTo(UNCERTAIN);
        assertThat(observed).hasSize(1);
    }

    @ParameterizedTest @ValueSource(ints = {400, 401, 403, 409, 422, 429, 500, 503})
    void providerFailuresAreConservativeAndDoNotRetry(int status) {
        ResendEmailClient client = client(Duration.ofSeconds(3));
        reply(status, "{\"message\":\"" + KEY + " private-token " + TO + "\"}");
        assertThat(client.send(client.prepare(message()))).isEqualTo(UNCERTAIN);
        assertThat(observed).hasSize(1);
    }

    @Test void redirectsCannotForwardTheAuthorizationOrPayload() {
        ResendEmailClient client = client(Duration.ofSeconds(3));
        replies.add(exchange -> {
            exchange.getResponseHeaders().set("Location", origin + "/redirected");
            exchange.sendResponseHeaders(307, -1);
        });
        assertThat(client.send(client.prepare(message()))).isEqualTo(UNCERTAIN);
        assertThat(observed).hasSize(1);
        assertThat(observed.getFirst().uri().getPath()).isEqualTo("/emails");
    }

    @ParameterizedTest @ValueSource(strings = {"oversized", "content-type", "encoding", "deep", "huge-id"})
    void untrustedResponseShapeOrEncodingCannotAccreditAcceptance(String problem) {
        ResendEmailClient client = client(Duration.ofSeconds(3));
        replies.add(exchange -> {
            String body = switch (problem) {
                case "oversized" -> "{\"id\":\"accepted\"}" + " ".repeat(ResendEmailClient.MAX_RESPONSE_BYTES + 1);
                case "deep" -> "[".repeat(30) + "{}" + "]".repeat(30);
                case "huge-id" -> "{\"id\":\"" + "a".repeat(300) + "\"}";
                default -> "{\"id\":\"accepted\"}";
            };
            exchange.getResponseHeaders().set("Content-Type", problem.equals("content-type") ? "text/html" : "application/json");
            if (problem.equals("encoding")) exchange.getResponseHeaders().set("Content-Encoding", "gzip");
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        });
        assertThat(client.send(client.prepare(message()))).isEqualTo(UNCERTAIN);
        assertThat(observed).hasSize(1);
    }

    @Test void overflowingAStreamingResponseCancelsBeforeItsDeadlineOrEndOfBody() {
        ResendEmailClient client = client(Duration.ofSeconds(3));
        replies.add(exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write(("{\"id\":\"accepted\"}" + " ".repeat(ResendEmailClient.MAX_RESPONSE_BYTES))
                    .getBytes(StandardCharsets.UTF_8));
            exchange.getResponseBody().flush();
            awaitRelease();
        });
        long started = System.nanoTime();
        assertThat(client.send(client.prepare(message()))).isEqualTo(UNCERTAIN);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(2));
        assertThat(observed).hasSize(1);
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void deadlineIncludesStalledHeadersAndBody(boolean headers) {
        ResendEmailClient client = client(Duration.ofMillis(500));
        replies.add(exchange -> {
            if (headers) awaitRelease();
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write('{');
            exchange.getResponseBody().flush();
            if (!headers) awaitRelease();
        });
        long started = System.nanoTime();
        assertThat(client.send(client.prepare(message()))).isEqualTo(UNCERTAIN);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(3));
        assertThat(observed).hasSize(1);
    }

    @Test void interruptionAndTransportFailureDoNotExposeCausesOrCreateAnotherSend() {
        HttpClient http = mock(HttpClient.class);
        CompletableFuture<HttpResponse<byte[]>> pending = new CompletableFuture<>();
        doReturn(pending).when(http).sendAsync(any(), any());
        ResendEmailClient client = new ResendEmailClient(KEY, http);
        clients.add(client);
        Thread.currentThread().interrupt();
        assertThat(client.send(client.prepare(message()))).isEqualTo(UNCERTAIN);
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        Thread.interrupted();
        assertThat(pending.isCancelled()).isTrue();
        verify(http, times(1)).sendAsync(any(), any());

        doReturn(CompletableFuture.failedFuture(new IOException(KEY + TO + HTML))).when(http).sendAsync(any(), any());
        assertThat(client.send(client.prepare(message()))).isEqualTo(UNCERTAIN);
        verify(http, times(2)).sendAsync(any(), any());
        assertThat(observed).isEmpty();
    }

    @Test void productionRequestHasAFixedHttpsEndpointAndFiniteTimeout() {
        HttpClient http = mock(HttpClient.class);
        doReturn(CompletableFuture.failedFuture(new IOException("synthetic"))).when(http).sendAsync(any(), any());
        ResendEmailClient client = new ResendEmailClient(KEY, http);
        clients.add(client);
        assertThat(client.send(client.prepare(message()))).isEqualTo(UNCERTAIN);
        ArgumentCaptor<HttpRequest> request = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).sendAsync(request.capture(), any());
        assertThat(request.getValue().uri()).isEqualTo(URI.create("https://api.resend.com/emails"));
        assertThat(request.getValue().timeout()).contains(Duration.ofSeconds(10));
    }

    @ParameterizedTest @ValueSource(strings = {"https://127.0.0.1:1234", "http://localhost:1234", "http://example.invalid:1234",
            "http://127.0.0.1", "http://127.0.0.1:1234/foreign", "http://user@127.0.0.1:1234", "http://127.0.0.1:1234/?secret=x"})
    void testEndpointSeamOnlyAllowsLiteralLoopbackOrigins(String endpoint) {
        assertThatThrownBy(() -> new ResendEmailClient(KEY, URI.create(endpoint), Duration.ofSeconds(3)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Email transport fixture is not valid.").hasNoCause();
    }

    @Test void fixtureTimeoutsCannotBeAbsentZeroNegativeOrAboveTheProductionBound() {
        for (Duration timeout : new Duration[]{null, Duration.ZERO, Duration.ofMillis(-1), Duration.ofSeconds(11)}) {
            assertThatThrownBy(() -> new ResendEmailClient(KEY, origin, timeout))
                    .isInstanceOf(IllegalArgumentException.class).hasMessage("Email transport fixture is not valid.");
        }
    }

    @Test void diagnosticRepresentationsAndClosedClientAreSafe() {
        ResendEmailClient client = client(Duration.ofSeconds(3));
        ResendEmailClient.Message message = message();
        ResendEmailClient.Prepared prepared = client.prepare(message);
        assertThat(message.toString()).isEqualTo("ResendEmailMessage[redacted]");
        assertThat(prepared.toString()).isEqualTo("PreparedResendEmail[redacted]");
        assertThat(client.toString()).isEqualTo("ResendEmailClient[redacted]");
        client.close();
        assertThatThrownBy(() -> client.prepare(message)).isInstanceOf(IllegalStateException.class).hasNoCause();
        assertThat(client.send(prepared)).isEqualTo(UNCERTAIN);
        assertThat(observed).isEmpty();
    }

    private ResendEmailClient client(Duration timeout) {
        ResendEmailClient client = new ResendEmailClient(KEY, origin, timeout);
        clients.add(client);
        return client;
    }

    private static ResendEmailClient.Message message() {
        return new ResendEmailClient.Message(FROM, TO, SUBJECT, TEXT, HTML);
    }

    private void reply(int status, String body) {
        replies.add(exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        });
    }

    private void awaitRelease() {
        try {
            if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("Fixture was not released");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private record Observed(String method, URI uri, String authorization, String contentType, byte[] body) { }
    @FunctionalInterface private interface Reply { void respond(HttpExchange exchange) throws IOException; }
}
