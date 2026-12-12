package com.leonardorozza.mvgrreparacionesbackend.consent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.utils.jwt.JwtUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Full filter chain over a real PostgreSQL: public documents, acceptance, registration evidence (synthetic data only). */
@SpringBootTest(properties = {"security.rate-limit.enabled=false", "mail.enabled=false", "mercadopago.enabled=false",
        "mercadopago.checkout-enabled=false", "photos.private.enabled=false", "spring.config.import=",
        "spring.config.additional-location=", "spring.config.location=optional:classpath:/application.properties"})
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ConsentHttpIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("ordenfix_consent_http").withUsername("ordenfix").withPassword("ordenfix");
    private static final String PASSWORD = "consent-http-synthetic-password";

    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy security;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JwtUtils jwt;
    private final ObjectMapper json = new ObjectMapper();
    private MockMvc mvc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.PostgreSQLDialect");
    }

    @BeforeEach
    void clean() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
        jdbc.execute("TRUNCATE legal_acceptance, legal_document RESTART IDENTITY");
    }

    @AfterEach
    void dropInjectedFailure() {
        jdbc.execute("DROP TRIGGER IF EXISTS trg_test_fail ON legal_acceptance");
    }

    // ---------- nothing published: behaves as before ----------

    @Test
    void nothingPublishedMeansEmptyListsAndRegistrationWithoutConsent() throws Exception {
        mvc.perform(get("/api/legales/documentos")).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        Actor actor = actor("ADMIN", true);
        auth(get("/api/legales/pendientes"), actor).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        auth(get("/api/legales/aceptaciones"), actor).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        String email = email();
        register(email, null, "203.0.113.9", "agent").andExpect(status().isCreated());
        assertThat(count("SELECT count(*) FROM users WHERE email=?", email)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM legal_acceptance")).isZero();
        // The field is ignored while nothing is published.
        register(email(), List.of(1234L), "203.0.113.9", "agent").andExpect(status().isCreated());
    }

    // ---------- public documents ----------

    @Test
    void publicEndpointsServeTheCurrentDocumentsAndAnyPublishedVersionWithoutAuthentication() throws Exception {
        long v1 = publish("TERMINOS", "1", "Términos v1", "contenido uno", "now() - interval '2 days'");
        long v2 = publish("TERMINOS", "2", "Términos v2", "contenido dos", "now() - interval '1 day'");
        long privacy = publish("PRIVACIDAD", "1", "Privacidad", "privacidad", "now() - interval '1 day'");
        long future = publish("PRIVACIDAD", "2", "Futura", "futura", "now() + interval '1 day'");

        JsonNode list = body(mvc.perform(get("/api/legales/documentos")).andExpect(status().isOk()));
        assertThat(list).hasSize(2);
        JsonNode terms = list.get(0).path("tipo").asText().equals("TERMINOS") ? list.get(0) : list.get(1);
        assertThat(terms.path("id").asLong()).isEqualTo(v2);
        assertThat(terms.path("version").asText()).isEqualTo("2");
        assertThat(terms.path("titulo").asText()).isEqualTo("Términos v2");
        assertThat(terms.path("contenido").asText()).isEqualTo("contenido dos");
        assertThat(terms.path("sha256").asText()).hasSize(64);
        assertThat(terms.path("publicadoEn").asText()).isNotBlank();
        assertThat(list.findValues("id").stream().map(JsonNode::asLong)).containsExactlyInAnyOrder(v2, privacy);

        mvc.perform(get("/api/legales/documentos/" + v1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value("1")).andExpect(jsonPath("$.contenido").value("contenido uno"));
        mvc.perform(get("/api/legales/documentos/" + future)).andExpect(status().isNotFound());
        mvc.perform(get("/api/legales/documentos/999999")).andExpect(status().isNotFound());
    }

    // ---------- authenticated endpoints ----------

    @Test
    void privateEndpointsRequireAuthentication() throws Exception {
        mvc.perform(get("/api/legales/pendientes")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/legales/aceptaciones")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/legales/aceptaciones").contentType(APPLICATION_JSON).content("{\"documentos\":[1]}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aNewVersionMakesTheDocumentPendingAgainAndAcceptanceClearsIt() throws Exception {
        long terms = publish("TERMINOS", "1", "T1", "t1", "now() - interval '2 days'");
        long privacy = publish("PRIVACIDAD", "1", "P1", "p1", "now() - interval '2 days'");
        Actor admin = actor("ADMIN", true);
        assertThat(ids(auth(get("/api/legales/pendientes"), admin))).containsExactlyInAnyOrder(terms, privacy);

        auth(accept(terms, privacy), admin).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].contexto").value("REACEPTACION"));
        assertThat(ids(auth(get("/api/legales/pendientes"), admin))).isEmpty();
        // Idempotent.
        auth(accept(terms, privacy), admin).andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM legal_acceptance WHERE user_id=?", admin.user())).isEqualTo(2);

        long terms2 = publish("TERMINOS", "2", "T2", "t2", "now() - interval '1 hour'");
        assertThat(ids(auth(get("/api/legales/pendientes"), admin))).containsExactly(terms2);
        // The superseded version can no longer be accepted.
        auth(accept(terms), admin).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DOCUMENTOS_LEGALES_DESACTUALIZADOS"));
        auth(accept(terms2), admin).andExpect(status().isOk());
        assertThat(ids(auth(get("/api/legales/pendientes"), admin))).isEmpty();

        JsonNode history = body(auth(get("/api/legales/aceptaciones"), admin).andExpect(status().isOk()));
        assertThat(history).hasSize(3);
        assertThat(history.get(0).path("documentoId").asLong()).isEqualTo(terms2);
        assertThat(history.get(0).fieldNames()).toIterable()
                .containsExactlyInAnyOrder("id", "documentoId", "tipo", "version", "titulo", "sha256", "contexto", "aceptadoEn");
    }

    @Test
    void acceptingRejectsUnknownOrNotCurrentIdsAtomicallyAndEmptyBodies() throws Exception {
        long terms = publish("TERMINOS", "1", "T1", "t1", "now() - interval '1 day'");
        Actor user = actor("USER", true);
        auth(accept(terms, 987654L), user).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DOCUMENTOS_LEGALES_DESACTUALIZADOS"));
        assertThat(count("SELECT count(*) FROM legal_acceptance")).isZero();
        auth(post("/api/legales/aceptaciones").contentType(APPLICATION_JSON).content("{\"documentos\":[]}"), user)
                .andExpect(status().isBadRequest());
        auth(post("/api/legales/aceptaciones").contentType(APPLICATION_JSON).content("{}"), user)
                .andExpect(status().isBadRequest());
        // Both roles may accept; user and workshop come from the principal.
        auth(accept(terms), user).andExpect(status().isOk());
        assertThat(jdbc.queryForMap("SELECT user_id, taller_id FROM legal_acceptance"))
                .containsEntry("user_id", user.user()).containsEntry("taller_id", user.workshop());
    }

    /** A real race: the winner's row is uncommitted while the request checks, then blocks its insert and commits. */
    @Test
    void aRequestThatLosesTheRaceReturnsTheWinnersAcceptance() throws Exception {
        Actor actor = actor("ADMIN", true);
        long terms = publish("TERMINOS", "1", "Términos", "uno", "now() - interval '1 day'");
        try (var winner = POSTGRES.createConnection(""); var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            winner.setAutoCommit(false);
            try (var insert = winner.createStatement()) {
                insert.executeUpdate("INSERT INTO legal_acceptance(user_id,taller_id,document_id,aceptado_en,contexto) VALUES ("
                        + actor.user() + "," + actor.workshop() + "," + terms + ",now(),'REACEPTACION')");
            }
            var loser = pool.submit(() -> auth(accept(terms), actor).andReturn().getResponse());
            long deadline = System.nanoTime() + java.time.Duration.ofSeconds(15).toNanos();
            while (count("SELECT count(*) FROM pg_locks WHERE NOT granted") == 0) {
                assertThat(System.nanoTime()).as("the losing insert never blocked").isLessThan(deadline);
                Thread.sleep(20);
            }
            winner.commit();
            var response = loser.get(15, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(response.getStatus()).isEqualTo(200);
            assertThat(json.readTree(response.getContentAsString())).hasSize(1);
        }
        assertThat(count("SELECT count(*) FROM legal_acceptance WHERE user_id=?", actor.user())).isEqualTo(1);
    }

    @Test
    void usersNeverSeeOrAffectEachOthersAcceptances() throws Exception {
        long terms = publish("TERMINOS", "1", "T1", "t1", "now() - interval '1 day'");
        Actor a = actor("ADMIN", true);
        Actor b = actor("ADMIN", true);
        auth(accept(terms), a).andExpect(status().isOk());
        assertThat(ids(auth(get("/api/legales/pendientes"), b))).containsExactly(terms);
        auth(get("/api/legales/aceptaciones"), b).andExpect(jsonPath("$").isEmpty());
        auth(get("/api/legales/aceptaciones"), a).andExpect(jsonPath("$.length()").value(1));
        // Extra properties cannot choose another actor.
        auth(post("/api/legales/aceptaciones").contentType(APPLICATION_JSON)
                .content("{\"documentos\":[" + terms + "],\"userId\":" + a.user() + ",\"tallerId\":" + a.workshop() + "}"), b)
                .andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM legal_acceptance WHERE user_id=? AND taller_id=?", b.user(), b.workshop())).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM legal_acceptance WHERE user_id=?", a.user())).isEqualTo(1);
    }

    @Test
    void unverifiedEmailKeepsAccessToConsentButNotToBusinessEndpoints() throws Exception {
        long terms = publish("TERMINOS", "1", "T1", "t1", "now() - interval '1 day'");
        Actor pending = actor("ADMIN", false);
        auth(get("/api/legales/pendientes"), pending).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        auth(accept(terms), pending).andExpect(status().isOk());
        auth(get("/api/legales/aceptaciones"), pending).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        auth(get("/api/clientes"), pending).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("EMAIL_NO_VERIFICADO"));
    }

    // ---------- registration ----------

    @Test
    void registrationWithoutTheExactCurrentDocumentsIsRejectedAndCreatesNothing() throws Exception {
        long oldTerms = publish("TERMINOS", "1", "T1", "t1", "now() - interval '2 days'");
        long terms = publish("TERMINOS", "2", "T2", "t2", "now() - interval '1 day'");
        long privacy = publish("PRIVACIDAD", "1", "P1", "p1", "now() - interval '1 day'");
        long talleres = count("SELECT count(*) FROM talleres");
        long usersBefore = count("SELECT count(*) FROM users");
        List<List<Long>> attempts = java.util.Arrays.asList(null, List.of(), List.of(terms), List.of(privacy),
                List.of(oldTerms, privacy), List.of(terms, privacy, 424242L));
        for (List<Long> attempt : attempts) {
            String email = email();
            register(email, attempt, "203.0.113.5", "agent")
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DOCUMENTOS_LEGALES_DESACTUALIZADOS"));
            assertThat(count("SELECT count(*) FROM users WHERE email=?", email)).isZero();
        }
        assertThat(count("SELECT count(*) FROM talleres")).isEqualTo(talleres);
        assertThat(count("SELECT count(*) FROM users")).isEqualTo(usersBefore);
        assertThat(count("SELECT count(*) FROM legal_acceptance")).isZero();
    }

    @Test
    void successfulRegistrationStoresEvidenceWithIpAndSanitizedUserAgent() throws Exception {
        long terms = publish("TERMINOS", "1", "T1", "t1", "now() - interval '1 day'");
        long privacy = publish("PRIVACIDAD", "1", "P1", "p1", "now() - interval '1 day'");
        String email = email();
        String agent = "Mozilla/5.0 (Test) " + "x".repeat(600);
        register(email, List.of(privacy, terms, terms), "203.0.113.77", agent).andExpect(status().isCreated());
        var rows = jdbc.queryForList("""
                SELECT a.document_id, a.contexto, a.ip, a.user_agent, a.user_id, a.taller_id, u.taller_id AS user_taller
                FROM legal_acceptance a JOIN users u ON u.id=a.user_id WHERE u.email=? ORDER BY a.document_id
                """, email);
        assertThat(rows).hasSize(2);
        assertThat(rows).extracting(r -> r.get("document_id")).containsExactly(terms, privacy);
        for (var row : rows) {
            assertThat(row.get("contexto")).isEqualTo("REGISTRO");
            assertThat(row.get("ip")).isEqualTo("203.0.113.77");
            assertThat(row.get("taller_id")).isEqualTo(row.get("user_taller"));
            String stored = (String) row.get("user_agent");
            assertThat(stored).hasSizeLessThanOrEqualTo(512).startsWith("Mozilla/5.0").doesNotContainPattern("\\p{Cntrl}");
        }
    }

    @Test
    void aFailureAfterTheAccountInsertRollsBackTheWholeRegistration() throws Exception {
        long terms = publish("TERMINOS", "1", "T1", "t1", "now() - interval '1 day'");
        jdbc.execute("""
                CREATE OR REPLACE FUNCTION test_fail_acceptance() RETURNS trigger LANGUAGE plpgsql AS
                $$ BEGIN RAISE EXCEPTION 'synthetic failure'; END $$
                """);
        jdbc.execute("CREATE TRIGGER trg_test_fail BEFORE INSERT ON legal_acceptance FOR EACH ROW EXECUTE FUNCTION test_fail_acceptance()");
        long talleres = count("SELECT count(*) FROM talleres");
        long suscripciones = count("SELECT count(*) FROM suscripciones");
        String email = email();
        register(email, List.of(terms), "203.0.113.5", "agent").andExpect(status().is5xxServerError());
        assertThat(count("SELECT count(*) FROM users WHERE email=?", email)).isZero();
        assertThat(count("SELECT count(*) FROM talleres")).isEqualTo(talleres);
        assertThat(count("SELECT count(*) FROM suscripciones")).isEqualTo(suscripciones);
    }

    // ---------- helpers ----------

    private ResultActions register(String email, List<Long> documents, String remoteAddr, String agent) throws Exception {
        Map<String, Object> payload = new java.util.LinkedHashMap<>(Map.of("nombreTaller", "Taller Consent", "nombreAdmin", "Titular",
                "email", email, "password", PASSWORD));
        if (documents != null) payload.put("documentosAceptados", documents);
        return mvc.perform(post("/api/auth/register").contentType(APPLICATION_JSON).header("User-Agent", agent)
                .with(request -> { request.setRemoteAddr(remoteAddr); return request; })
                .content(json.writeValueAsString(payload)));
    }

    private MockHttpServletRequestBuilder accept(long... documents) throws Exception {
        return post("/api/legales/aceptaciones").contentType(APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("documentos", java.util.Arrays.stream(documents).boxed().toList())));
    }

    private long publish(String tipo, String version, String titulo, String contenido, String publishedAt) {
        return jdbc.queryForObject("INSERT INTO legal_document(tipo,version,titulo,contenido,sha256,publicado_en) VALUES(?,?,?,?,"
                + "encode(sha256(convert_to(?,'UTF8')),'hex')," + publishedAt + ") RETURNING id", Long.class,
                tipo, version, titulo, contenido, contenido);
    }

    private ResultActions auth(MockHttpServletRequestBuilder builder, Actor actor) throws Exception {
        String token = jwt.generateToken(new AuthenticatedUserPrincipal(
                users.findSessionByIdAndTallerId(actor.user(), actor.workshop()).orElseThrow()), actor.workshop());
        return mvc.perform(builder.header("Authorization", "Bearer " + token));
    }

    private Actor actor(String role, boolean verified) {
        long workshop = jdbc.queryForObject("INSERT INTO talleres(nombre) VALUES('Consent HTTP') RETURNING id", Long.class);
        long user = jdbc.queryForObject("""
                INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version)
                VALUES('consent actor',?,?,?,?,true,?,0) RETURNING id
                """, Long.class, email(), encoder.encode(PASSWORD), role, workshop, verified);
        return new Actor(user, workshop);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private List<Long> ids(ResultActions result) throws Exception {
        return body(result).findValues("id").stream().map(JsonNode::asLong).toList();
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private static String email() { return UUID.randomUUID() + "@consent.synthetic.invalid"; }

    private record Actor(long user, long workshop) { }
}
