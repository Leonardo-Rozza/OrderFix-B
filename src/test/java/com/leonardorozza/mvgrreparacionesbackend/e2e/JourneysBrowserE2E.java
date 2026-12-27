package com.leonardorozza.mvgrreparacionesbackend.e2e;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leonardorozza.mvgrreparacionesbackend.MvgrReparacionesBackendApplication;
import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;
import com.leonardorozza.mvgrreparacionesbackend.consent.ClientEvidence;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.RegisterRequestDto;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.LegacyRegistrationAccountWriter;
import com.leonardorozza.mvgrreparacionesbackend.support.RecordingEmailSender;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Opt-in browser journeys: the name matches neither the ordinary *Test nor *IT gates, so run it with
 * {@code -Dit.test=JourneysBrowserE2E} (see the frontend {@code npm run test:e2e:real}).
 *
 * <p>Real PostgreSQL (Testcontainers), the complete Boot/Tomcat application, JWT/BCrypt/CORS and a real
 * browser subprocess; nothing is mocked. Two synthetic published documents make registration and the
 * re-acceptance gate real. It verifies, from the database, registration with acceptance evidence,
 * employees, repairs with budgets and manual collections.
 *
 * <p>Publishing a new version mid-run is requested by the browser through a file in a control directory
 * ({@code <name>.request} containing a version such as {@code 2.0}); this harness inserts the document
 * and renames the request to {@code .done}.
 */
@SpringBootTest(classes = MvgrReparacionesBackendApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.config.import=", "spring.config.additional-location=",
                "spring.config.location=optional:classpath:/application.properties"})
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class JourneysBrowserE2E {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String FRONTEND_ORIGIN = "http://127.0.0.1:5175";
    private static final String PASSWORD = "Clave-sintetica-E2E-123";
    private static final String RESET_PASSWORD = "Clave-renovada-E2E-456";
    private static final String RUN_ID = UUID.randomUUID().toString();
    private static final String BASELINE_EMAIL = "browser-baseline@ordenfix-e2e.test";
    private static final List<String> COUNTED_TABLES = List.of("users", "talleres", "suscripciones", "auth_tokens", "clientes",
            "equipos", "reparaciones", "presupuestos", "presupuesto_items", "cobros", "legal_acceptance");
    private static final List<String> UNCHANGED_TABLES = List.of("articulos", "repuestos",
            "subscription_provider_links", "payment_events", "subscription_payments", "taller_qr_cobro");
    private static final List<String> PROJECTS = List.of("desktop", "mobile-320");

    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("ordenfix_journeys_browser").withUsername("ordenfix").withPassword("ordenfix");

    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;
    @Autowired LegacyRegistrationAccountWriter accountWriter;
    @Autowired RecordingEmailSender recordingEmails;
    @LocalServerPort int port;
    @TempDir Path evidenceDirectory;

    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("spring.datasource.url", POSTGRES.getJdbcUrl());
        values.put("spring.datasource.username", POSTGRES.getUsername());
        values.put("spring.datasource.password", POSTGRES.getPassword());
        values.put("spring.datasource.driver-class-name", "org.postgresql.Driver");
        values.put("spring.datasource.hikari.maximum-pool-size", "4");
        values.put("spring.flyway.enabled", "true");
        values.put("spring.jpa.hibernate.ddl-auto", "validate");
        values.put("spring.jpa.properties.hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect");
        values.put("spring.jpa.open-in-view", "false");
        values.put("server.address", "127.0.0.1");
        values.put("server.shutdown", "immediate");
        values.put("server.forward-headers-strategy", "none");
        values.put("app.cors.allowed-origins", FRONTEND_ORIGIN);
        values.put("app.public-url", FRONTEND_ORIGIN);
        values.put("security.rate-limit.enabled", "true");
        values.put("security.rate-limit.register.requests", "20");
        values.put("security.rate-limit.login.requests", "60"); // many logins per journey; production remains ten.
        values.put("security.rate-limit.account-recovery.requests", "60");
        values.put("security.rate-limit.public-tracking-read.requests", "600"); // also covers the public documents read.
        values.put("security.rate-limit.register.window", "1h");
        values.put("security.jwt.secret", "journeys-browser-synthetic-jwt-secret-at-least-32-bytes");
        values.put("security.jwt.issuer", "ordenfix-journeys-browser");
        values.put("security.jwt.audience", "ordenfix-journeys-browser-api");
        values.put("security.session.idle-timeout", "PT1H");
        values.put("security.session.max-lifetime", "PT12H");
        values.put("DEVICE_CREDENTIALS_ENCRYPTION_KEY", Base64.getEncoder().encodeToString("dddddddddddddddddddddddddddddddd".getBytes(StandardCharsets.US_ASCII)));
        values.put("mail.enabled", "false");
        values.put("auth.token.reset-horas", "1");
        values.put("photos.private.enabled", "false");
        values.put("mercadopago.enabled", "false");
        values.put("mercadopago.checkout-enabled", "false");
        values.put("admin.user", "Browser baseline");
        values.put("admin.email", BASELINE_EMAIL);
        values.put("admin.password", "Browser-baseline-synthetic-123");
        values.put("plan.trial-dias", "14");
        values.put("plan.free.max-reparaciones-mes", "25");
        values.forEach((key, value) -> registry.add(key, () -> value));
    }

    @Test void browserVerifiesConsentRegistrationEmployeesRepairsAndManualCollections() throws Exception {
        Path frontend = Path.of(System.getProperty("ordenfix.browser.frontend", "../mvgr-reparaciones-frontend")).toRealPath();
        assertThat(frontend.resolve("package.json")).isRegularFile();
        assertThat(frontend.resolve("playwright.real.config.ts")).isRegularFile();
        assertThat(port).isPositive();

        // Legacy accounts are created while nothing is published (registration would otherwise demand the documents).
        jdbc.execute("TRUNCATE legal_acceptance, legal_document RESTART IDENTITY");
        Map<String, Identity> repairAccounts = prepareFreeRepairAccounts();
        BaselineAccount otherWorkshop = baselineAccount();
        // Two synthetic published documents: from here registration requires the checkbox.
        Documents documents = new Documents(
                publish("TERMINOS", "1.0", "Términos y Condiciones", termsText("1.0")),
                publish("PRIVACIDAD", "1.0", "Política de Privacidad", "# Política de Privacidad\n\nTexto sintético de laboratorio.\n"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM legal_document", Long.class)).isEqualTo(2);
        // These pre-existing owners accepted the documents before the run, so their journeys stay free of the gate.
        acceptSeed(otherWorkshop.userId(), otherWorkshop.tallerId(), documents);
        repairAccounts.values().forEach(identity -> acceptSeed(identity.userId(), identity.tallerId(), documents));
        Map<String, Long> baseline = counts();
        Map<String, List<String>> unchangedRows = unchangedRows();
        Map<Long, String> originalCobros = cobroRows();
        assertThat(baseline.get("users")).as("DataLoader baseline exists before any browser request").isPositive();
        Instant started = jdbc.queryForObject("SELECT clock_timestamp()", OffsetDateTime.class).toInstant();
        Path mailbox = Files.createDirectory(evidenceDirectory.resolve("mailbox"));
        recordingEmails.captureVerificationTokens(mailbox);
        Path resetMailbox = Files.createDirectory(evidenceDirectory.resolve("password-reset-mailbox"));
        recordingEmails.capturePasswordResetEmails(resetMailbox);
        Path control = Files.createDirectory(evidenceDirectory.resolve("control"));
        Path report = evidenceDirectory.resolve("browser-evidence.json");
        Path log = evidenceDirectory.resolve("playwright.log");
        ProcessBuilder builder = new ProcessBuilder("npm", "exec", "--", "playwright", "test", "--config=playwright.real.config.ts")
                .directory(frontend.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
        builder.environment().put("ORDENFIX_E2E_API_URL", "http://127.0.0.1:" + port);
        builder.environment().put("ORDENFIX_E2E_RUN_ID", RUN_ID);
        builder.environment().put("ORDENFIX_E2E_REPORT", report.toString());
        builder.environment().put("ORDENFIX_E2E_MAILBOX", mailbox.toString());
        builder.environment().put("ORDENFIX_E2E_RESET_MAILBOX", resetMailbox.toString());
        builder.environment().put("ORDENFIX_E2E_CONTROL", control.toString());
        Process process = builder.start();
        Map<Long, OwnedProcess> descendants = new LinkedHashMap<>();
        Throwable primary = null;
        try {
            long until = System.nanoTime() + Duration.ofMinutes(8).toNanos();
            boolean finished = false;
            while (System.nanoTime() < until) {
                rememberDescendants(process, descendants);
                servePublishRequests(control);
                if (process.waitFor(200, TimeUnit.MILLISECONDS)) { finished = true; break; }
            }
            rememberDescendants(process, descendants);
            assertThat(finished).as("Playwright exceeded eight minutes.\n%s", tail(log)).isTrue();
            assertThat(process.exitValue()).as("Playwright failed.\n%s", tail(log)).isZero();
            Instant finishedAt = jdbc.queryForObject("SELECT clock_timestamp()", OffsetDateTime.class).toInstant();
            verifyReport(report, documents, baseline, otherWorkshop, repairAccounts, unchangedRows, originalCobros, started, finishedAt);
            try (var files = Files.list(resetMailbox)) {
                assertThat(files.map(path -> path.getFileName().toString()).toList()).containsExactlyInAnyOrderElementsOf(
                        PROJECTS.stream().map(project -> Base64.getUrlEncoder().withoutPadding()
                                .encodeToString(("created-" + project + "-" + RUN_ID + "@ordenfix-e2e.test").getBytes(StandardCharsets.UTF_8)) + ".html").toList());
            }
        } catch (Throwable failure) {
            primary = failure; throw failure;
        } finally {
            recordingEmails.captureVerificationTokens(null);
            recordingEmails.capturePasswordResetEmails(null);
            try { stopOwnedProcesses(process, descendants); }
            catch (Throwable cleanup) { if (primary != null) primary.addSuppressed(cleanup); else throw cleanup; }
        }
    }

    // ---------- documents ----------

    private record Documents(long termsV1, long privacyV1) {
        List<Long> ids() { return List.of(termsV1, privacyV1); }
    }

    private static String termsText(String version) {
        return "# Términos y Condiciones\n\nVersión " + version + ". Texto sintético de laboratorio. "
                + "Consultá la [Política de Privacidad](/privacidad).\n";
    }

    private long publish(String tipo, String version, String titulo, String contenido) {
        return jdbc.queryForObject("INSERT INTO legal_document(tipo,version,titulo,contenido,sha256,publicado_en) VALUES(?,?,?,?,"
                + "encode(sha256(convert_to(?,'UTF8')),'hex'),now()) RETURNING id", Long.class, tipo, version, titulo, contenido, contenido);
    }

    /** The browser asks for a newer terms version through the control directory. */
    private void servePublishRequests(Path control) throws IOException {
        List<Path> requests;
        try (var files = Files.list(control)) { requests = files.filter(path -> path.getFileName().toString().endsWith(".request")).toList(); }
        for (Path request : requests) {
            String version = Files.readString(request).trim();
            assertThat(version).matches("[0-9]\\.[0-9]");
            publish("TERMINOS", version, "Términos y Condiciones", termsText(version));
            Files.move(request, control.resolve(request.getFileName().toString().replaceFirst("\\.request$", ".done")));
        }
    }

    private void acceptSeed(long userId, long tallerId, Documents documents) {
        for (long document : documents.ids()) {
            assertThat(jdbc.update("INSERT INTO legal_acceptance(user_id,taller_id,document_id,aceptado_en,contexto) VALUES(?,?,?,now(),'REGISTRO')",
                    userId, tallerId, document)).isEqualTo(1);
        }
    }

    /** Acceptance evidence of one user, checked against legal_acceptance. Returns the acceptance row ids. */
    private List<Long> verifyAcceptances(long userId, long tallerId, Collection<Long> documentIds, String context,
                                         Instant started, Instant finished) {
        var rows = jdbc.queryForList("SELECT id,document_id,taller_id,ip,user_agent,aceptado_en FROM legal_acceptance WHERE user_id=? AND contexto=? ORDER BY id",
                userId, context);
        assertThat(rows.stream().map(row -> ((Number) row.get("document_id")).longValue()).toList())
                .containsExactlyInAnyOrderElementsOf(documentIds);
        for (var row : rows) {
            assertThat(((Number) row.get("taller_id")).longValue()).isEqualTo(tallerId);
            assertThat(row.get("ip")).isEqualTo("127.0.0.1");
            assertThat((String) row.get("user_agent")).contains("Chrome/");
            Instant at = ((OffsetDateTime) row.get("aceptado_en")).toInstant();
            assertThat(at).isBetween(started, finished);
        }
        return rows.stream().map(row -> ((Number) row.get("id")).longValue()).toList();
    }

    // ---------- report ----------

    private void verifyReport(Path report, Documents documents, Map<String, Long> baseline, BaselineAccount otherWorkshop,
                              Map<String, Identity> repairAccounts, Map<String, List<String>> unchangedRows,
                              Map<Long, String> originalCobros, Instant started, Instant finished) throws Exception {
        assertThat(report).isRegularFile();
        assertThat(Files.size(report)).isBetween(1L, 262_144L);
        JsonNode entries = JSON.readTree(Files.readAllBytes(report));
        assertThat(entries.isArray()).isTrue();
        assertThat(entries).hasSize(13);
        List<String> scenarios = new ArrayList<>();
        Set<String> emails = new HashSet<>();
        Set<Long> users = new HashSet<>(), workshops = new HashSet<>(), employees = new HashSet<>(), clients = new HashSet<>();
        Set<Long> repairClients = new HashSet<>(), equipment = new HashSet<>(), repairs = new HashSet<>(), budgets = new HashSet<>();
        Set<String> trackingCodes = new HashSet<>();
        Set<Long> collectionEmployees = new HashSet<>(), collectionClients = new HashSet<>(), collectionEquipment = new HashSet<>();
        Set<Long> collectionRepairs = new HashSet<>(), cobros = new HashSet<>();
        Set<Long> acceptanceIds = new HashSet<>();
        int owners = 0, employeesCreated = 0, recoveries = 0;
        for (JsonNode entry : entries) {
            assertThat(entry.isObject()).isTrue();
            String scenario = text(entry, "case"), project = text(entry, "project"), email = text(entry, "email");
            assertThat(scenario).isIn("created", "blocked", "gate", "employees", "repair-approved", "repair-rejected", "collections");
            assertThat(project).isIn("desktop", "mobile-320", "gate");
            scenarios.add(scenario + ":" + project);
            if (scenario.startsWith("repair-")) {
                assertThat(entry.properties()).extracting(Map.Entry::getKey).containsExactlyInAnyOrder(
                        "case", "project", "email", "ownerId", "clientId", "equipmentId", "repairId", "budgetId", "trackingCode");
                assertThat(email).isEqualTo(repairEmail(project));
                verifyRepair(entry, project, repairAccounts.get(project), started, finished);
                assertThat(repairClients.add(positiveId(entry, "clientId"))).isTrue();
                assertThat(equipment.add(positiveId(entry, "equipmentId"))).isTrue();
                assertThat(repairs.add(positiveId(entry, "repairId"))).isTrue();
                assertThat(budgets.add(positiveId(entry, "budgetId"))).isTrue();
                assertThat(trackingCodes.add(text(entry, "trackingCode"))).isTrue();
                continue;
            }
            assertThat(entry.properties()).extracting(Map.Entry::getKey).containsExactlyInAnyOrderElementsOf(switch (scenario) {
                case "blocked" -> Set.of("case", "project", "email");
                case "gate" -> Set.of("case", "project", "email", "documentIds", "gateVersion");
                case "created" -> Set.of("case", "project", "email", "documentIds", "historyDocumentIds", "recovery");
                case "employees" -> Set.of("case", "project", "email", "documentIds", "ownerId", "otherOwnerId", "employee", "client",
                        "employeeDocumentIds");
                default -> Set.of("case", "project", "email", "documentIds", "ownerId", "otherOwnerId", "employee", "clientId",
                        "equipmentId", "repairId", "originalCobroId", "correctedCobroId", "employeeDocumentIds");
            });
            assertThat(email).isEqualTo(scenario + "-" + project + "-" + RUN_ID + "@ordenfix-e2e.test");
            assertThat(emails.add(email)).isTrue();
            if (scenario.equals("blocked")) {
                assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email=?", Long.class, email)).isZero();
                continue;
            }
            assertThat(longs(entry.path("documentIds"))).containsExactlyInAnyOrderElementsOf(documents.ids());
            var identity = verifyRegistration(email, scenario.equals("created"), started, finished);
            owners++;
            assertThat(users.add(identity.userId())).isTrue(); assertThat(workshops.add(identity.tallerId())).isTrue();
            assertThat(jdbc.queryForList("SELECT id FROM users WHERE taller_id=? AND role='ADMIN'", Long.class, identity.tallerId()))
                    .containsExactly(identity.userId());
            List<Long> registered = verifyAcceptances(identity.userId(), identity.tallerId(), documents.ids(), "REGISTRO", started, finished);
            acceptanceIds.addAll(registered);
            switch (scenario) {
                case "created" -> {
                    assertThat(longs(entry.path("historyDocumentIds"))).containsExactlyInAnyOrderElementsOf(documents.ids());
                    verifyPasswordRecovery(entry, project, identity, started, finished);
                    recoveries++;
                }
                case "gate" -> {
                    String version = text(entry, "gateVersion");
                    long terms = jdbc.queryForObject("SELECT id FROM legal_document WHERE tipo='TERMINOS' AND version=?", Long.class, version);
                    assertThat(terms).isNotEqualTo(documents.termsV1());
                    acceptanceIds.addAll(verifyAcceptances(identity.userId(), identity.tallerId(), List.of(terms), "REACEPTACION", started, finished));
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM legal_acceptance WHERE user_id=?", Long.class, identity.userId())).isEqualTo(3);
                }
                case "employees" -> {
                    long employeeId = positiveId(entry.path("employee"), "id");
                    verifyEmployee(entry, project, identity, otherWorkshop);
                    employeesCreated++;
                    assertThat(employees.add(employeeId)).isTrue();
                    assertThat(clients.add(positiveId(entry.path("client"), "id"))).isTrue();
                    assertThat(longs(entry.path("employeeDocumentIds"))).containsExactlyInAnyOrderElementsOf(documents.ids());
                    // The employee is re-prompted on first login and accepts the same documents.
                    acceptanceIds.addAll(verifyAcceptances(employeeId, identity.tallerId(), documents.ids(), "REACEPTACION", started, finished));
                }
                default -> {
                    long employeeId = positiveId(entry.path("employee"), "id");
                    verifyCollections(entry, project, identity, otherWorkshop, started, finished);
                    employeesCreated++;
                    assertThat(collectionEmployees.add(employeeId)).isTrue();
                    assertThat(collectionClients.add(positiveId(entry, "clientId"))).isTrue();
                    assertThat(collectionEquipment.add(positiveId(entry, "equipmentId"))).isTrue();
                    assertThat(collectionRepairs.add(positiveId(entry, "repairId"))).isTrue();
                    assertThat(cobros.add(positiveId(entry, "originalCobroId"))).isTrue();
                    assertThat(cobros.add(positiveId(entry, "correctedCobroId"))).isTrue();
                    assertThat(longs(entry.path("employeeDocumentIds"))).containsExactlyInAnyOrderElementsOf(documents.ids());
                    acceptanceIds.addAll(verifyAcceptances(employeeId, identity.tallerId(), documents.ids(), "REACEPTACION", started, finished));
                }
            }
        }
        assertThat(scenarios).containsExactlyInAnyOrder("created:desktop", "created:mobile-320", "blocked:desktop", "blocked:mobile-320",
                "gate:gate", "employees:desktop", "employees:mobile-320", "repair-approved:desktop", "repair-approved:mobile-320",
                "repair-rejected:desktop", "repair-rejected:mobile-320", "collections:desktop", "collections:mobile-320");
        assertThat(owners).isEqualTo(7);
        assertThat(users).hasSize(7); assertThat(workshops).hasSize(7);
        assertThat(employees).hasSize(2).doesNotContainAnyElementsOf(users);
        assertThat(clients).hasSize(2);
        assertThat(repairClients).hasSize(4).doesNotContainAnyElementsOf(clients);
        assertThat(equipment).hasSize(4); assertThat(repairs).hasSize(4);
        assertThat(budgets).hasSize(4); assertThat(trackingCodes).hasSize(4);
        assertThat(collectionEmployees).hasSize(2).doesNotContainAnyElementsOf(users).doesNotContainAnyElementsOf(employees);
        assertThat(collectionClients).hasSize(2).doesNotContainAnyElementsOf(clients).doesNotContainAnyElementsOf(repairClients);
        assertThat(collectionEquipment).hasSize(2).doesNotContainAnyElementsOf(equipment);
        assertThat(collectionRepairs).hasSize(2).doesNotContainAnyElementsOf(repairs);
        assertThat(cobros).hasSize(4).noneMatch(originalCobros::containsKey);
        Map<Long, String> remainingCobros = cobroRows();
        for (long id : cobros) assertThat(remainingCobros.remove(id)).as("expected newly created collection %s", id).isNotNull();
        assertThat(remainingCobros).as("every pre-existing or unrelated collection retains its row and xmin").isEqualTo(originalCobros);
        verifyFreeRepairAccounts(repairAccounts, started, finished);
        assertThat(unchangedRows()).isEqualTo(unchangedRows);
        // Login and profile reads must not mutate the pre-existing administrator or workshop.
        assertThat(baselineAccount()).isEqualTo(otherWorkshop);
        Map<String, Long> after = counts();
        assertThat(after.get("users") - baseline.get("users")).isEqualTo(owners + employeesCreated);
        assertThat(after.get("clientes") - baseline.get("clientes")).isEqualTo(8);
        assertThat(after.get("cobros") - baseline.get("cobros")).isEqualTo(4);
        for (String table : List.of("equipos", "reparaciones")) {
            assertThat(after.get(table) - baseline.get(table)).as("repair graph delta for %s", table).isEqualTo(6);
        }
        for (String table : List.of("presupuestos", "presupuesto_items")) {
            assertThat(after.get(table) - baseline.get(table)).as("repair graph delta for %s", table).isEqualTo(4);
        }
        for (String table : List.of("talleres", "suscripciones")) {
            assertThat(after.get(table) - baseline.get(table)).as("durable delta for %s", table).isEqualTo(owners);
        }
        // Per owner: one verification token; recovered owners also keep the one current reset token.
        assertThat(after.get("auth_tokens") - baseline.get("auth_tokens")).isEqualTo(owners + employeesCreated + recoveries);
        // Every acceptance created during the run is one the browser journeys were verified against.
        assertThat(after.get("legal_acceptance") - baseline.get("legal_acceptance")).isEqualTo(acceptanceIds.size());
    }

    private static List<Long> longs(JsonNode node) {
        assertThat(node.isArray()).isTrue();
        List<Long> result = new ArrayList<>();
        for (JsonNode value : node) { assertThat(value.isIntegralNumber()).isTrue(); result.add(value.longValue()); }
        return result;
    }

    private void verifyPasswordRecovery(JsonNode entry, String project, Identity identity, Instant started, Instant finished) {
        JsonNode recovery = entry.path("recovery");
        assertThat(recovery.isObject()).isTrue();
        assertThat(recovery.properties()).extracting(Map.Entry::getKey).containsExactlyInAnyOrder("resetTokenHash", "replacedTokenHash");
        String hash = text(recovery, "resetTokenHash"), replaced = text(recovery, "replacedTokenHash");
        assertThat(hash).matches("[0-9a-f]{64}"); assertThat(replaced).matches("[0-9a-f]{64}").isNotEqualTo(hash);
        var rows = jdbc.queryForList("SELECT token_hash,created_at,expira_en,usado_en FROM auth_tokens WHERE user_id=? AND tipo='RESET_PASSWORD'", identity.userId());
        assertThat(rows).hasSize(1); var token = rows.getFirst();
        assertThat(token.get("token_hash")).isEqualTo(hash);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_tokens WHERE token_hash=?", Long.class, replaced)).isZero();
        LocalDateTime created = localTimestamp(token, "created_at"), used = localTimestamp(token, "usado_en");
        LocalDateTime expires = localTimestamp(token, "expira_en");
        withinRun(created, started, finished); withinRun(used, started, finished);
        assertThat(used).isAfterOrEqualTo(created).isBefore(expires);
        assertThat(expires).isBetween(created.plusMinutes(59), created.plusMinutes(61));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email=?", Long.class,
                "reset-missing-" + project + "-" + RUN_ID + "@ordenfix-e2e.test")).isZero();
    }

    private Identity verifyRegistration(String email, boolean recovered, Instant started, Instant finished) {
        var rows = jdbc.queryForList("""
                SELECT u.id,u.taller_id,u.username,u.email,u.password,u.role,u.active,u.email_verificado,u.token_version,
                       t.nombre,t.telefono,t.activo,s.plan,s.estado,s.fecha_inicio,s.fecha_fin_trial
                  FROM users u JOIN talleres t ON t.id=u.taller_id JOIN suscripciones s ON s.taller_id=t.id WHERE u.email=?
                """, email);
        assertThat(rows).hasSize(1); var row = rows.getFirst();
        long userId = ((Number) row.get("id")).longValue(), tallerId = ((Number) row.get("taller_id")).longValue();
        assertThat(row.get("username")).isEqualTo("Prueba local"); assertThat(row.get("nombre")).isEqualTo("Laboratorio OrdenFix");
        assertThat(row.get("telefono")).isNull(); assertThat(row.get("role")).isEqualTo("ADMIN");
        assertThat(row.get("active")).isEqualTo(true); assertThat(row.get("activo")).isEqualTo(true);
        assertThat(row.get("email_verificado")).isEqualTo(true);
        assertThat(((Number) row.get("token_version")).longValue()).isEqualTo(recovered ? 1 : 0);
        assertThat(row.get("plan")).isEqualTo("FREE"); assertThat(row.get("estado")).isEqualTo("TRIAL");
        LocalDate start = ((java.sql.Date) row.get("fecha_inicio")).toLocalDate();
        assertThat(((java.sql.Date) row.get("fecha_fin_trial")).toLocalDate()).isEqualTo(start.plusDays(14));
        var encoder = new BCryptPasswordEncoder();
        assertThat(encoder.matches(recovered ? RESET_PASSWORD : PASSWORD, (String) row.get("password"))).isTrue();
        if (recovered) assertThat(encoder.matches(PASSWORD, (String) row.get("password"))).isFalse();
        assertEmailConfirmed(userId, recovered ? 2 : 1);
        return new Identity(userId, tallerId);
    }

    private void assertEmailConfirmed(long userId) {
        assertEmailConfirmed(userId, 1);
    }

    private void assertEmailConfirmed(long userId, int expectedTokens) {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_tokens WHERE user_id=?", Long.class, userId)).isEqualTo(expectedTokens);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_tokens WHERE user_id=? AND tipo='VERIFICACION_EMAIL' AND usado_en IS NOT NULL AND usado_en>=created_at AND usado_en<expira_en", Long.class, userId)).isEqualTo(1);
    }

    private Map<Long, String> cobroRows() {
        Map<Long, String> rows = new LinkedHashMap<>();
        for (var row : jdbc.queryForList("SELECT c.id,to_jsonb(c)::text || ':' || c.xmin::text AS snapshot FROM public.cobros c ORDER BY c.id")) {
            rows.put(((Number) row.get("id")).longValue(), (String) row.get("snapshot"));
        }
        return rows;
    }

    private void verifyCollections(JsonNode entry, String project, Identity owner, BaselineAccount otherWorkshop,
                                   Instant started, Instant finished) {
        assertThat(positiveId(entry, "ownerId")).isEqualTo(owner.userId());
        assertThat(positiveId(entry, "otherOwnerId")).isEqualTo(otherWorkshop.userId());
        assertThat(owner.tallerId()).isNotEqualTo(otherWorkshop.tallerId());
        JsonNode employee = entry.path("employee");
        assertThat(employee.isObject()).isTrue();
        assertThat(employee.properties()).extracting(Map.Entry::getKey).containsExactlyInAnyOrder("id", "email");
        long employeeId = positiveId(employee, "id");
        String employeeEmail = "cobro-user-" + project + "-" + RUN_ID + "@ordenfix-e2e.test";
        assertThat(text(employee, "email")).isEqualTo(employeeEmail);
        var employeeRows = jdbc.queryForList("""
                SELECT username,password,role,active,email_verificado,token_version FROM users
                 WHERE id=? AND taller_id=? AND email=?
                """, employeeId, owner.tallerId(), employeeEmail);
        assertThat(employeeRows).hasSize(1); var user = employeeRows.getFirst();
        assertThat(user.get("username")).isEqualTo("Empleado cobros"); assertThat(user.get("role")).isEqualTo("USER");
        assertThat(user.get("active")).isEqualTo(true); assertThat(user.get("email_verificado")).isEqualTo(true);
        assertThat(((Number) user.get("token_version")).longValue()).isZero();
        assertThat(new BCryptPasswordEncoder().matches(PASSWORD, (String) user.get("password"))).isTrue();
        assertThat(jdbc.queryForList("SELECT id FROM users WHERE taller_id=?", Long.class, owner.tallerId()))
                .containsExactlyInAnyOrder(owner.userId(), employeeId);
        assertEmailConfirmed(employeeId);
        long clientId = positiveId(entry, "clientId"), equipmentId = positiveId(entry, "equipmentId"), repairId = positiveId(entry, "repairId");
        var repairRows = jdbc.queryForList("""
                SELECT r.estado,r.descripcion_problema,r.precio_estimado,r.precio_final,r.created_at,
                       r.fecha_conformidad_entrega,r.garantia_dias,r.garantia_inicio,r.garantia_fin,
                       e.marca,e.modelo,c.nombre,c.apellido,c.telefono,c.email,c.direccion
                  FROM reparaciones r JOIN equipos e ON e.id=r.equipo_id JOIN clientes c ON c.id=e.cliente_id
                 WHERE r.id=? AND e.id=? AND c.id=? AND r.taller_id=? AND e.taller_id=? AND c.taller_id=?
                """, repairId, equipmentId, clientId, owner.tallerId(), owner.tallerId(), owner.tallerId());
        assertThat(repairRows).hasSize(1); var repair = repairRows.getFirst();
        assertThat(repair.get("estado")).isEqualTo("ENTREGADO"); assertThat(repair.get("descripcion_problema")).isEqualTo("No carga");
        assertThat((BigDecimal) repair.get("precio_estimado")).isEqualByComparingTo("50000"); assertThat(repair.get("precio_final")).isNull();
        assertThat(repair.get("marca")).isEqualTo("Motorola"); assertThat(repair.get("modelo")).isEqualTo("G31");
        assertThat(repair.get("nombre")).isEqualTo("Cliente cobros"); assertThat(repair.get("apellido")).isEqualTo("Prueba local");
        assertThat(repair.get("telefono")).isEqualTo(project.equals("desktop") ? "1155000401" : "1155000402");
        assertThat(repair.get("email")).isNull(); assertThat(repair.get("direccion")).isNull();
        LocalDateTime delivered = localTimestamp(repair, "fecha_conformidad_entrega");
        withinRun(delivered, started, finished); withinRun(localTimestamp(repair, "created_at"), started, finished);
        assertThat(delivered).isAfterOrEqualTo(localTimestamp(repair, "created_at"));
        LocalDate warrantyStart = ((java.sql.Date) repair.get("garantia_inicio")).toLocalDate();
        assertThat(warrantyStart).isEqualTo(delivered.toLocalDate());
        assertThat(((Number) repair.get("garantia_dias")).intValue()).isEqualTo(90);
        assertThat(((java.sql.Date) repair.get("garantia_fin")).toLocalDate()).isEqualTo(warrantyStart.plusDays(90));
        assertThat(jdbc.queryForList("SELECT id FROM reparaciones WHERE taller_id=?", Long.class, owner.tallerId())).containsExactly(repairId);
        assertThat(jdbc.queryForList("SELECT id FROM clientes WHERE taller_id=?", Long.class, owner.tallerId())).containsExactly(clientId);
        assertThat(jdbc.queryForObject("SELECT reparaciones_mes FROM suscripciones WHERE taller_id=?", Integer.class, owner.tallerId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM presupuestos WHERE reparacion_id=?", Long.class, repairId)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM repuestos WHERE reparacion_id=?", Long.class, repairId)).isZero();
        long originalId = positiveId(entry, "originalCobroId"), correctedId = positiveId(entry, "correctedCobroId");
        assertThat(originalId).isNotEqualTo(correctedId);
        Map<Long, Map<String, Object>> cobros = new LinkedHashMap<>();
        for (var row : jdbc.queryForList("SELECT * FROM cobros WHERE reparacion_id=? AND taller_id=?", repairId, owner.tallerId())) {
            cobros.put(((Number) row.get("id")).longValue(), row);
        }
        assertThat(cobros.keySet()).containsExactlyInAnyOrder(originalId, correctedId);
        var original = cobros.get(originalId); var corrected = cobros.get(correctedId);
        verifyCollectionAmount(original, "50000", "EXTERNO-50000", "Carga manual inicial");
        verifyCollectionAmount(corrected, "30000", "EXTERNO-30000", "Importe corregido");
        LocalDateTime originalAt = localTimestamp(original, "created_at"), cancelledAt = localTimestamp(original, "anulado_at");
        LocalDateTime correctedAt = localTimestamp(corrected, "created_at");
        withinRun(originalAt, started, finished); withinRun(cancelledAt, started, finished); withinRun(correctedAt, started, finished);
        assertThat(originalAt).isAfterOrEqualTo(delivered);
        assertThat(cancelledAt).isAfterOrEqualTo(originalAt); assertThat(correctedAt).isAfterOrEqualTo(cancelledAt);
        assertThat(((Number) original.get("anulado_por_id")).longValue()).isEqualTo(owner.userId());
        assertThat(original.get("motivo_anulacion")).isEqualTo("Importe cargado incorrectamente");
        assertThat(corrected.get("anulado_at")).isNull(); assertThat(corrected.get("anulado_por_id")).isNull();
        assertThat(corrected.get("motivo_anulacion")).isNull();
        BigDecimal active = jdbc.queryForObject("SELECT coalesce(sum(monto),0) FROM cobros WHERE reparacion_id=? AND taller_id=? AND anulado_at IS NULL",
                BigDecimal.class, repairId, owner.tallerId());
        assertThat(active).isEqualByComparingTo("30000");
        assertThat(((BigDecimal) repair.get("precio_estimado")).subtract(active)).isEqualByComparingTo("20000");
        // There is no creator-ID column: the USER who records the amount is evidenced by browser JWT/HTTP.
        // The original fields and repeated-annulment response are compared by the browser;
        // SQL independently verifies the retained values and the actual ADMIN who annulled the row.
    }

    private static void verifyCollectionAmount(Map<String, Object> row, String amount, String reference, String note) {
        assertThat((BigDecimal) row.get("monto")).isEqualByComparingTo(amount);
        assertThat(row.get("metodo")).isEqualTo("TRANSFERENCIA");
        assertThat(row.get("referencia")).isEqualTo(reference); assertThat(row.get("observaciones")).isEqualTo(note);
    }

    private static String repairEmail(String project) {
        return "repair-free-" + project + "-" + RUN_ID + "@ordenfix-e2e.test";
    }

    private Map<String, List<String>> unchangedRows() {
        Map<String, List<String>> rows = new LinkedHashMap<>();
        for (String table : UNCHANGED_TABLES) {
            rows.put(table, jdbc.queryForList("SELECT to_jsonb(t)::text || ':' || t.xmin::text FROM public."
                    + table + " t ORDER BY 1", String.class));
        }
        return rows;
    }

    private void verifyFreeRepairAccounts(Map<String, Identity> accounts, Instant started, Instant finished) {
        // The finite fixture does not freeze application time or claim a month/year rollover test.
        assertThat(YearMonth.from(started.atZone(clock.getZone())))
                .as("run must remain within one application month to assert the two-use counter")
                .isEqualTo(YearMonth.from(finished.atZone(clock.getZone())));
        for (var entry : accounts.entrySet()) {
            var identity = entry.getValue();
            var rows = jdbc.queryForList("""
                    SELECT u.username,u.email,u.role,u.active,u.email_verificado,u.token_version,
                           t.nombre,t.activo,s.plan,s.estado,s.fecha_fin_trial,s.consumo_mes,s.reparaciones_mes
                      FROM users u JOIN talleres t ON t.id=u.taller_id JOIN suscripciones s ON s.taller_id=t.id
                     WHERE u.id=? AND t.id=?
                    """, identity.userId(), identity.tallerId());
            assertThat(rows).hasSize(1); var row = rows.getFirst();
            assertThat(row.get("username")).isEqualTo("Titular reparaciones");
            assertThat(row.get("email")).isEqualTo(repairEmail(entry.getKey())); assertThat(row.get("role")).isEqualTo("ADMIN");
            assertThat(row.get("active")).isEqualTo(true); assertThat(row.get("email_verificado")).isEqualTo(true);
            assertThat(((Number) row.get("token_version")).longValue()).isZero();
            assertThat(row.get("nombre")).isEqualTo("Taller sin cobros"); assertThat(row.get("activo")).isEqualTo(true);
            assertThat(row.get("plan")).isEqualTo("FREE"); assertThat(row.get("estado")).isEqualTo("ACTIVA");
            assertThat(row.get("fecha_fin_trial")).isNull();
            assertThat(row.get("consumo_mes")).isEqualTo(YearMonth.from(finished.atZone(clock.getZone())).toString());
            assertThat(((Number) row.get("reparaciones_mes")).intValue()).isEqualTo(2);
            assertThat(jdbc.queryForList("SELECT id FROM users WHERE taller_id=?", Long.class, identity.tallerId()))
                    .containsExactly(identity.userId());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_tokens WHERE user_id=?", Long.class, identity.userId())).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM reparaciones WHERE taller_id=?", Long.class, identity.tallerId())).isEqualTo(2);
        }
    }

    private void verifyRepair(JsonNode entry, String project, Identity owner, Instant started, Instant finished) {
        assertThat(owner).isNotNull(); assertThat(positiveId(entry, "ownerId")).isEqualTo(owner.userId());
        long clientId = positiveId(entry, "clientId"), equipmentId = positiveId(entry, "equipmentId");
        long repairId = positiveId(entry, "repairId"), budgetId = positiveId(entry, "budgetId");
        boolean approved = text(entry, "case").equals("repair-approved");
        String phone = project.equals("desktop") ? (approved ? "1155000201" : "1155000202")
                : (approved ? "1155000301" : "1155000302");
        var graphs = jdbc.queryForList("""
                SELECT r.estado,r.descripcion_problema,r.precio_estimado,r.precio_final,r.codigo_seguimiento,r.numero_orden,
                       r.fecha_conformidad_entrega,r.garantia_dias,r.garantia_inicio,r.garantia_fin,r.created_at,r.updated_at,
                       e.marca,e.modelo,c.nombre,c.apellido,c.telefono,c.email,c.direccion
                  FROM reparaciones r JOIN equipos e ON e.id=r.equipo_id JOIN clientes c ON c.id=e.cliente_id
                 WHERE r.id=? AND e.id=? AND c.id=? AND r.taller_id=? AND e.taller_id=? AND c.taller_id=?
                """, repairId, equipmentId, clientId, owner.tallerId(), owner.tallerId(), owner.tallerId());
        assertThat(graphs).hasSize(1); var repair = graphs.getFirst();
        assertThat(repair.get("estado")).isEqualTo("ENTREGADO"); assertThat(repair.get("descripcion_problema")).isEqualTo("No carga");
        assertThat((BigDecimal) repair.get("precio_estimado")).isEqualByComparingTo("50000"); assertThat(repair.get("precio_final")).isNull();
        assertThat(repair.get("codigo_seguimiento")).isEqualTo(text(entry, "trackingCode"));
        assertThat(text(entry, "trackingCode")).matches("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{8}");
        assertThat((String) repair.get("numero_orden")).matches("ORD-[0-9]{4}-[0-9]{4}");
        assertThat(repair.get("marca")).isEqualTo("Motorola"); assertThat(repair.get("modelo")).isEqualTo("G31");
        assertThat(repair.get("nombre")).isEqualTo("Cliente recorrido"); assertThat(repair.get("apellido")).isEqualTo("Prueba local");
        assertThat(repair.get("telefono")).isEqualTo(phone); assertThat(repair.get("email")).isNull(); assertThat(repair.get("direccion")).isNull();
        LocalDateTime created = localTimestamp(repair, "created_at"), delivered = localTimestamp(repair, "fecha_conformidad_entrega");
        withinRun(created, started, finished); withinRun(delivered, started, finished);
        assertThat(delivered).isAfterOrEqualTo(created); withinRun(localTimestamp(repair, "updated_at"), started, finished);
        assertThat(((Number) repair.get("garantia_dias")).intValue()).isEqualTo(90);
        LocalDate warrantyStart = ((java.sql.Date) repair.get("garantia_inicio")).toLocalDate();
        assertThat(warrantyStart).isEqualTo(delivered.toLocalDate());
        assertThat(((java.sql.Date) repair.get("garantia_fin")).toLocalDate()).isEqualTo(warrantyStart.plusDays(90));
        var budgets = jdbc.queryForList("""
                SELECT estado,tipo,total,validez_dias,valido_hasta,observaciones,fecha_respuesta,created_at,updated_at
                  FROM presupuestos WHERE id=? AND reparacion_id=? AND taller_id=?
                """, budgetId, repairId, owner.tallerId());
        assertThat(budgets).hasSize(1); var budget = budgets.getFirst();
        assertThat(budget.get("estado")).isEqualTo(approved ? "APROBADO" : "RECHAZADO"); assertThat(budget.get("tipo")).isEqualTo("ORIGINAL");
        assertThat((BigDecimal) budget.get("total")).isEqualByComparingTo("50000");
        assertThat(((Number) budget.get("validez_dias")).intValue()).isEqualTo(7); assertThat(budget.get("observaciones")).isNull();
        LocalDateTime response = localTimestamp(budget, "fecha_respuesta"), budgetCreated = localTimestamp(budget, "created_at");
        withinRun(budgetCreated, started, finished); withinRun(response, started, finished);
        withinRun(localTimestamp(budget, "updated_at"), started, finished);
        assertThat(response).isAfterOrEqualTo(budgetCreated).isBeforeOrEqualTo(delivered);
        assertThat(localTimestamp(budget, "valido_hasta")).isAfter(response);
        withinRun(localTimestamp(budget, "valido_hasta").minusDays(7), started, finished);
        var items = jdbc.queryForList("SELECT descripcion,cantidad,precio_unitario,tipo_item,calidad FROM presupuesto_items WHERE presupuesto_id=?", budgetId);
        assertThat(items).hasSize(1); var item = items.getFirst();
        assertThat(item.get("descripcion")).isEqualTo("Reparacion de carga"); assertThat(((Number) item.get("cantidad")).intValue()).isEqualTo(1);
        assertThat((BigDecimal) item.get("precio_unitario")).isEqualByComparingTo("50000");
        assertThat(item.get("tipo_item")).isEqualTo("MANO_DE_OBRA"); assertThat(item.get("calidad")).isNull();
        assertThat(jdbc.queryForList("SELECT id FROM presupuestos WHERE reparacion_id=?", Long.class, repairId)).containsExactly(budgetId);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cobros WHERE reparacion_id=?", Long.class, repairId)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM repuestos WHERE reparacion_id=?", Long.class, repairId)).isZero();
    }

    private static LocalDateTime localTimestamp(Map<String, Object> row, String column) {
        assertThat(row.get(column)).as("persisted timestamp %s", column).isInstanceOf(java.sql.Timestamp.class);
        return ((java.sql.Timestamp) row.get(column)).toLocalDateTime();
    }

    private static void withinRun(LocalDateTime value, Instant started, Instant finished) {
        ZoneId zone = ZoneId.systemDefault();
        assertThat(value).isBetween(LocalDateTime.ofInstant(started, zone), LocalDateTime.ofInstant(finished, zone));
    }

    private BaselineAccount baselineAccount() {
        var rows = jdbc.queryForList("""
                SELECT u.id,u.taller_id,to_jsonb(u)::text || ':' || u.xmin::text AS user_row,
                       to_jsonb(t)::text || ':' || t.xmin::text AS workshop_row
                  FROM users u JOIN talleres t ON t.id=u.taller_id
                 WHERE u.email='browser-baseline@ordenfix-e2e.test' AND u.role='ADMIN'
                   AND u.active AND u.email_verificado AND t.activo
                """);
        assertThat(rows).hasSize(1); var row = rows.getFirst();
        return new BaselineAccount(((Number) row.get("id")).longValue(), ((Number) row.get("taller_id")).longValue(),
                (String) row.get("user_row"), (String) row.get("workshop_row"));
    }

    private void verifyEmployee(JsonNode entry, String project, Identity owner, BaselineAccount otherWorkshop) {
        assertThat(positiveId(entry, "ownerId")).isEqualTo(owner.userId());
        assertThat(positiveId(entry, "otherOwnerId")).isEqualTo(otherWorkshop.userId());
        assertThat(owner.tallerId()).isNotEqualTo(otherWorkshop.tallerId());
        JsonNode employee = entry.path("employee"), client = entry.path("client");
        assertThat(employee.isObject()).isTrue(); assertThat(client.isObject()).isTrue();
        assertThat(employee.properties()).extracting(Map.Entry::getKey).containsExactlyInAnyOrder("id", "email");
        assertThat(client.properties()).extracting(Map.Entry::getKey).containsExactly("id");
        long employeeId = positiveId(employee, "id"), clientId = positiveId(client, "id");
        String employeeEmail = "employee-" + project + "-" + RUN_ID + "@ordenfix-e2e.test";
        assertThat(text(employee, "email")).isEqualTo(employeeEmail);
        var rows = jdbc.queryForList("""
                SELECT id,taller_id,username,email,password,role,active,email_verificado,token_version
                  FROM users WHERE email=?
                """, employeeEmail);
        assertThat(rows).hasSize(1); var user = rows.getFirst();
        assertThat(((Number) user.get("id")).longValue()).isEqualTo(employeeId);
        assertThat(((Number) user.get("taller_id")).longValue()).isEqualTo(owner.tallerId());
        assertThat(user.get("username")).isEqualTo("Empleado local");
        assertThat(user.get("email")).isEqualTo(employeeEmail); assertThat(user.get("role")).isEqualTo("USER");
        assertThat(user.get("active")).isEqualTo(false); assertThat(user.get("email_verificado")).isEqualTo(true);
        // The final inactive state now follows the employee's own confirmed exit.
        assertThat(((Number) user.get("token_version")).longValue()).isEqualTo(1L);
        assertThat(new BCryptPasswordEncoder().matches(PASSWORD, (String) user.get("password"))).isTrue();
        assertThat(jdbc.queryForList("SELECT id FROM users WHERE taller_id=?", Long.class, owner.tallerId()))
                .containsExactlyInAnyOrder(owner.userId(), employeeId);
        assertEmailConfirmed(employeeId);
        var clients = jdbc.queryForList("SELECT id,taller_id,nombre,apellido,telefono,email,direccion FROM clientes WHERE id=?", clientId);
        assertThat(clients).hasSize(1); var saved = clients.getFirst();
        assertThat(((Number) saved.get("taller_id")).longValue()).isEqualTo(owner.tallerId());
        assertThat(saved.get("nombre")).isEqualTo("Cliente empleado"); assertThat(saved.get("apellido")).isEqualTo("Prueba local");
        assertThat(saved.get("telefono")).isEqualTo(project.equals("desktop") ? "1155000101" : "1155000102");
        assertThat(saved.get("email")).isNull(); assertThat(saved.get("direccion")).isNull();
        assertThat(jdbc.queryForList("SELECT id FROM clientes WHERE taller_id=?", Long.class, owner.tallerId())).containsExactly(clientId);
        // Protected ZIP/XLSX bytes and isolation are covered by ExportBrowserE2E.
        // This employee gate verifies the protected UI entry and retired legacy GET.
    }

    private static long positiveId(JsonNode node, String field) {
        JsonNode value = node.path(field);
        assertThat(value.isIntegralNumber() && value.canConvertToLong()).as("report ID %s", field).isTrue();
        long result = value.longValue(); assertThat(result).isPositive(); return result;
    }

    private Map<String, Long> counts() {
        Map<String, Long> result = new LinkedHashMap<>();
        COUNTED_TABLES.forEach(table -> result.put(table, jdbc.queryForObject("SELECT count(*) FROM public." + table, Long.class))); return result;
    }


    private static String text(JsonNode node, String field) {
        assertThat(node.path(field).isTextual()).as("report field %s", field).isTrue();
        String value = node.path(field).textValue(); assertThat(value).isNotBlank(); return value;
    }

    private static void rememberDescendants(Process process, Map<Long, OwnedProcess> owned) {
        process.descendants().forEach(handle -> owned.putIfAbsent(handle.pid(), new OwnedProcess(handle, handle.info().startInstant())));
    }
    private static void stopOwnedProcesses(Process process, Map<Long, OwnedProcess> owned) throws Exception {
        rememberDescendants(process, owned);
        if (process.isAlive()) process.destroy();
        owned.values().stream().filter(OwnedProcess::stillOwnedAndAlive).forEach(value -> value.handle().destroy());
        long gracefulUntil = System.nanoTime() + Duration.ofSeconds(3).toNanos();
        while (System.nanoTime() < gracefulUntil && (process.isAlive() || owned.values().stream().anyMatch(OwnedProcess::stillOwnedAndAlive))) {
            process.waitFor(100, TimeUnit.MILLISECONDS);
            if (!process.isAlive()) TimeUnit.MILLISECONDS.sleep(50);
        }
        if (process.isAlive()) process.destroyForcibly();
        owned.values().stream().filter(OwnedProcess::stillOwnedAndAlive).forEach(value -> value.handle().destroyForcibly());
        process.waitFor(3, TimeUnit.SECONDS);
        long forcedUntil = System.nanoTime() + Duration.ofSeconds(3).toNanos();
        while (System.nanoTime() < forcedUntil && owned.values().stream().anyMatch(OwnedProcess::stillOwnedAndAlive)) TimeUnit.MILLISECONDS.sleep(50);
        assertThat(process.isAlive()).as("owned npm process must terminate").isFalse();
        assertThat(owned.values()).noneMatch(OwnedProcess::stillOwnedAndAlive);
        assertThat(owned.values()).as("process cleanup incomplete: a live process has no verifiable start identity")
                .noneMatch(OwnedProcess::identityUnavailableWhileAlive);
    }
    private static String tail(Path path) throws IOException {
        if (!Files.isRegularFile(path)) return "No Playwright log was produced.";
        try (var file = new java.io.RandomAccessFile(path.toFile(), "r")) {
            file.seek(Math.max(0, file.length() - 16_384));
            byte[] bytes = new byte[(int) (file.length() - file.getFilePointer())]; file.readFully(bytes);
            String[] lines = new String(bytes, StandardCharsets.UTF_8).split("\\R");
            return String.join("\n", Arrays.copyOfRange(lines, Math.max(0, lines.length - 60), lines.length));
        }
    }
    private Map<String, Identity> prepareFreeRepairAccounts() {
        Map<String, Identity> result = new LinkedHashMap<>();
        for (String project : PROJECTS) {
            var identity = accountWriter.create(new RegisterRequestDto("Taller sin cobros", null, "Titular reparaciones",
                    repairEmail(project), PASSWORD), ClientEvidence.NONE);
            // Only the owned fixture's identified rows change; this is not a simulated trial expiry.
            assertThat(jdbc.update("""
                    UPDATE public.suscripciones SET estado='ACTIVA',fecha_fin_trial=NULL
                     WHERE taller_id=? AND plan='FREE' AND estado='TRIAL'
                    """, identity.tallerId())).isEqualTo(1);
            assertThat(jdbc.update("""
                    UPDATE public.users SET email_verificado=true
                     WHERE id=? AND taller_id=? AND email=? AND role='ADMIN' AND active AND NOT email_verificado
                    """, identity.userId(), identity.tallerId(), repairEmail(project))).isEqualTo(1);
            result.put(project, new Identity(identity.userId(), identity.tallerId()));
        }
        assertThat(result.values()).extracting(Identity::tallerId).doesNotHaveDuplicates();
        return Map.copyOf(result);
    }

    private record Identity(long userId, long tallerId) { }
    private record BaselineAccount(long userId, long tallerId, String userRow, String workshopRow) { }
    private record OwnedProcess(ProcessHandle handle, java.util.Optional<Instant> started) {
        boolean stillOwnedAndAlive() {
            return handle.isAlive() && started.isPresent() && handle.info().startInstant().equals(started);
        }
        boolean identityUnavailableWhileAlive() {
            return handle.isAlive() && (started.isEmpty() || handle.info().startInstant().isEmpty());
        }
    }
}
