package com.leonardorozza.mvgrreparacionesbackend.solicitudes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryGuard;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryOutcome;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailSender;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Full filter chain, Flyway schema and email queue with a recording sender: no email leaves. */
@SpringBootTest(properties = {"security.rate-limit.enabled=false", "mail.enabled=true", "API_KEY_RESEND=",
        "mail.from=OrdenFix <noreply@synthetic.invalid>", "ordenfix.solicitudes.operator-email=operador@synthetic.invalid",
        "mercadopago.enabled=false", "mercadopago.checkout-enabled=false", "photos.private.enabled=false",
        "exports.jobs.enabled=false", "spring.config.import=", "spring.config.additional-location=",
        "spring.config.location=optional:classpath:/application.properties"})
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ConsumerRequestIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("ordenfix_solicitudes").withUsername("ordenfix").withPassword("ordenfix");
    private static final String OPERATOR = "operador@synthetic.invalid";

    record Sent(String to, String subject, String text, String html, String replyTo) { }

    static final class RecordingSender implements EmailSender {
        final List<Sent> sent = new CopyOnWriteArrayList<>();
        volatile EmailDeliveryOutcome outcome = EmailDeliveryOutcome.ACCEPTED;

        @Override public void enviar(String para, String asunto, String cuerpoHtml) {
            throw new AssertionError("The queue must reserve before sending");
        }

        @Override public EmailDeliveryOutcome enviarReservado(EmailDeliveryGuard.Permit permit, String para,
                String asunto, String cuerpoTexto, String cuerpoHtml, String responderA) {
            assertThat(permit).isNotNull();
            sent.add(new Sent(para, asunto, cuerpoTexto, cuerpoHtml, responderA));
            return outcome;
        }
    }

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

    @MockitoBean private ConsumerRequestDispatcher dispatcher;
    @Autowired private PlatformTransactionManager manager;
    @Autowired private BusinessCalendar calendar;
    @Autowired private WebApplicationContext context;
    @Autowired private FilterChainProxy security;
    @Autowired private JdbcTemplate jdbc;
    private final ObjectMapper json = new ObjectMapper();
    private final RecordingSender sender = new RecordingSender();
    private ConsumerRequestMailer mailer;
    private MockMvc mvc;

    @BeforeEach
    void clean() {
        // The shared test context replaces the admission guard; this queue is about living with the real one.
        var guard = new EmailDeliveryGuard(jdbc, manager, new SimpleMeterRegistry(), true, 80, 60);
        mailer = new ConsumerRequestMailer(jdbc, guard, sender, calendar, OPERATOR);
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
        jdbc.execute("TRUNCATE solicitudes_consumidor CASCADE");
        jdbc.execute("TRUNCATE email_send_recipient_cooldown, email_send_daily_budget");
    }

    @ParameterizedTest
    @CsvSource({"BAJA_PLAN,BAJ", "BAJA_CUENTA,BAJ", "ARREPENTIMIENTO,ARR"})
    void anybodyAsksWithoutSigningInAndGetsACode(String type, String prefix) throws Exception {
        JsonNode answer = body(ask(type, "  Ana@Synthetic.Invalid ", "Ya no lo uso").andExpect(status().isCreated()));

        assertThat(answer.path("codigo").asText()).matches(prefix + "-[2-9A-HJKMNP-Z]{4}-[2-9A-HJKMNP-Z]{4}");
        assertThat(answer.path("recibidaEn").asText()).isNotBlank();
        assertThat(answer.size()).isEqualTo(2);
        assertThat(jdbc.queryForMap("SELECT codigo,tipo,email,motivo,atendida_at FROM solicitudes_consumidor"))
                .containsEntry("codigo", answer.path("codigo").asText()).containsEntry("tipo", type)
                .containsEntry("email", "ana@synthetic.invalid").containsEntry("motivo", "Ya no lo uso")
                .containsEntry("atendida_at", null);
        verify(dispatcher).registered(any());
    }

    @Test
    void theReasonIsOptional() throws Exception {
        ask("BAJA_PLAN", "ana@synthetic.invalid", null).andExpect(status().isCreated());
        ask("BAJA_PLAN", "ana@synthetic.invalid", "   ").andExpect(status().isCreated());
        assertThat(jdbc.queryForList("SELECT motivo FROM solicitudes_consumidor", String.class)).containsOnlyNulls().hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "ana", "ana@", "ana@synthetic.invalid\\nBcc: otro@synthetic.invalid"})
    void anEmailThatCannotBeAnsweredIsRefused(String email) throws Exception {
        ask("BAJA_PLAN", email, null).andExpect(status().isBadRequest());
        assertThat(count()).isZero();
    }

    @Test
    void anUnknownTypeOrALongReasonIsRefused() throws Exception {
        ask("OTRA", "ana@synthetic.invalid", null).andExpect(status().isBadRequest());
        ask(null, "ana@synthetic.invalid", null).andExpect(status().isBadRequest());
        ask("BAJA_PLAN", "ana@synthetic.invalid", "x".repeat(1001)).andExpect(status().isBadRequest());
        assertThat(count()).isZero();
    }

    /** A person whose browser filled the hidden field must not believe the request was taken. */
    @Test
    void theHiddenFieldStopsARobotWithoutPretendingItWorked() throws Exception {
        mvc.perform(post("/api/solicitudes").contentType(APPLICATION_JSON)
                        .content("{\"tipo\":\"BAJA_PLAN\",\"email\":\"ana@synthetic.invalid\",\"sitioWeb\":\"https://x.invalid\"}"))
                .andExpect(status().isBadRequest());
        assertThat(count()).isZero();
    }

    @Test
    void theSixthRequestOfTheDayForOneEmailIsRefusedAndTheOthersAreNot() throws Exception {
        for (int i = 0; i < 5; i++) ask("BAJA_PLAN", "ana@synthetic.invalid", null).andExpect(status().isCreated());
        ask("ARREPENTIMIENTO", "ANA@synthetic.invalid", null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Ya recibimos")));
        ask("BAJA_PLAN", "beto@synthetic.invalid", null).andExpect(status().isCreated());
        jdbc.update("UPDATE solicitudes_consumidor SET created_at=created_at-INTERVAL '25 hours'");
        ask("BAJA_PLAN", "ana@synthetic.invalid", null).andExpect(status().isCreated());
    }

    @Test
    void bothEmailsLeaveOnceAndOnlyTheOperatorReadsTheReason() throws Exception {
        String code = body(ask("ARREPENTIMIENTO", "ana@synthetic.invalid", "<b>Motivo</b> privado")).path("codigo").asText();
        drain();
        drain();

        assertThat(sender.sent).extracting(Sent::to).containsExactlyInAnyOrder("ana@synthetic.invalid", OPERATOR);
        Sent requester = to("ana@synthetic.invalid");
        assertThat(requester.subject()).isEqualTo("Recibimos tu pedido de arrepentimiento");
        assertThat(requester.text()).contains(code).doesNotContain("Motivo");
        assertThat(requester.html()).contains(code).doesNotContain("Motivo");
        Sent operator = to(OPERATOR);
        assertThat(operator.subject()).contains(code);
        assertThat(operator.text()).contains("ana@synthetic.invalid", "<b>Motivo</b> privado", "No hay ninguna cuenta con ese email");
        assertThat(operator.html()).contains("&lt;b&gt;Motivo&lt;/b&gt;").doesNotContain("<b>Motivo</b>");
    }

    /** The sender of the application reads no mail: each side answers the other. */
    @Test
    void answeringEitherEmailReachesTheOtherSide() throws Exception {
        ask("BAJA_CUENTA", "ana@synthetic.invalid", null).andExpect(status().isCreated());
        drain();

        assertThat(to("ana@synthetic.invalid").replyTo()).isEqualTo(OPERATOR);
        assertThat(to(OPERATOR).replyTo()).isEqualTo("ana@synthetic.invalid");
        assertThat(to(OPERATOR).text()).contains("Si respondés este email, le llega a esa persona", "borrá el texto citado");
    }

    @Test
    void theOperatorReadsTheStateOfTheAccountAndTheRequesterDoesNot() throws Exception {
        workshopOf("titular@synthetic.invalid", "ADMIN");
        ask("BAJA_PLAN", "titular@synthetic.invalid", null).andExpect(status().isCreated());
        drain();

        assertThat(to(OPERATOR).text()).contains("Taller Sintético", "titular", "PRO ACTIVA", "tiene una suscripción en Mercado Pago");
        assertThat(to("titular@synthetic.invalid").text()).doesNotContain("Taller Sintético", "PRO ACTIVA");
    }

    @Test
    void aRefusedEmailIsTriedAgainLaterAndNeverInALoop() throws Exception {
        ask("BAJA_CUENTA", "ana@synthetic.invalid", null).andExpect(status().isCreated());
        sender.outcome = EmailDeliveryOutcome.UNCERTAIN;
        drain();
        assertThat(sender.sent).hasSize(2);
        assertThat(mailer.nextDue()).hasValueSatisfying(due -> assertThat(due).isPositive());

        sender.outcome = EmailDeliveryOutcome.ACCEPTED;
        due();
        drain();
        assertThat(sender.sent).hasSize(4);
        assertThat(mailer.nextDue()).isEmpty();
    }

    /** The operator receives one per request: the cooldown of the mailbox only delays the second. */
    @Test
    void aSecondRequestWaitsForTheMailboxCooldownInsteadOfBeingLost() throws Exception {
        ask("BAJA_PLAN", "ana@synthetic.invalid", null);
        ask("BAJA_PLAN", "beto@synthetic.invalid", null);
        drain();
        assertThat(sender.sent).filteredOn(sent -> sent.to().equals(OPERATOR)).hasSize(1);

        due();
        drain();
        assertThat(sender.sent).filteredOn(sent -> sent.to().equals(OPERATOR)).hasSize(2);
        assertThat(mailer.nextDue()).isEmpty();
    }

    @Test
    void anEmailThatNeverLeavesStopsAfterTwelveAttempts() throws Exception {
        ask("BAJA_PLAN", "ana@synthetic.invalid", null);
        sender.outcome = EmailDeliveryOutcome.PRE_SEND_FAILURE;
        for (int i = 0; i < 15; i++) {
            due();
            drain();
        }
        assertThat(sender.sent).hasSize(24);
        assertThat(mailer.nextDue()).isEmpty();
    }

    private void workshopOf(String email, String role) {
        long workshop = jdbc.queryForObject("INSERT INTO talleres(nombre,activo) VALUES('Taller Sintético',true) RETURNING id", Long.class);
        jdbc.update("INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version) VALUES(?,?,'x',?,?,true,true,0)",
                "u" + UUID.randomUUID(), email, role, workshop);
        jdbc.update("INSERT INTO suscripciones(taller_id,plan,estado,mp_preapproval_id) VALUES(?,'PRO','ACTIVA',?)",
                workshop, "pre-" + workshop);
    }

    private void drain() {
        for (int i = 0; i < 20 && mailer.sendNext(); i++) { /* one at a time */ }
    }

    /** Every pending email can be tried again now. */
    private void due() {
        jdbc.execute("TRUNCATE email_send_recipient_cooldown");
        jdbc.update("UPDATE solicitud_consumidor_emails SET proximo_intento_at=now() WHERE aceptado_at IS NULL");
    }

    private Sent to(String address) {
        return sender.sent.stream().filter(sent -> sent.to().equals(address)).findFirst().orElseThrow();
    }

    private int count() {
        return jdbc.queryForObject("SELECT count(*) FROM solicitudes_consumidor", Integer.class);
    }

    private ResultActions ask(String type, String email, String reason) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("tipo", type);
        request.put("email", email.replace("\\n", "\n"));
        if (reason != null) request.put("motivo", reason);
        return mvc.perform(post("/api/solicitudes").contentType(APPLICATION_JSON).content(json.writeValueAsString(request)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }
}
