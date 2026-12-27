package com.leonardorozza.mvgrreparacionesbackend.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureEffects;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.SubscriptionProviderLink;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.SubscriptionPayment;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionProviderLinkRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SubscriptionPaymentRepository;
import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.test.util.AopTestUtils;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.Base64;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;

import static org.mockito.Mockito.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Base para tests de integración (MockMvc sobre el stack real + H2).
 * Provee helpers de registro/login, autorización por header y atajos de JSON
 * para que cada test se lea como el flujo de negocio que prueba.
 *
 * No es transaccional a propósito: cada request corre en su propia transacción
 * (como en producción), así un 402/400 esperado no invalida el resto del test.
 * Para evitar choques, cada test usa emails/talleres únicos.
 */
@SpringBootTest
@Import(IntegrationTestBase.H2ClosureFixture.class)
public abstract class IntegrationTestBase {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private FilterChainProxy springSecurityFilterChain;

    @Autowired
    protected SuscripcionRepository suscripcionRepository;

    @Autowired private SubscriptionProviderLinkRepository providerLinks;
    @Autowired private SubscriptionPaymentRepository subscriptionPayments;
    @Autowired private Clock fixtureClock;
    @Autowired private MercadoPagoProperties fixturePaymentProperties;

    @Autowired private WorkshopClosureEffects fixtureClosureEffects;

    @BeforeEach
    protected void resetH2ClosureFixture() {
        Object target = AopTestUtils.getUltimateTargetObject(fixtureClosureEffects);
        if (mockingDetails(target).isMock()) reset(target);
    }

    /** Only Flyway-off H2 lacks the real PostgreSQL closure outbox. */
    @TestConfiguration(proxyBeanMethods = false)
    @Conditional(H2WithoutFlyway.class)
    public static class H2ClosureFixture {
        @Bean
        @Primary
        WorkshopClosureEffects h2FixtureClosureEffects() {
            return mock(WorkshopClosureEffects.class);
        }
    }

    public static class H2WithoutFlyway implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            var environment = context.getEnvironment();
            String datasourceUrl = environment.getProperty("spring.datasource.url", "");
            return datasourceUrl.startsWith("jdbc:h2:")
                    && "false".equals(environment.getProperty("spring.flyway.enabled"));
        }
    }

    /** Captura los emails "enviados" (reemplaza al SMTP real vía @Primary). */
    @Autowired
    protected RecordingEmailSender emails;

    protected MockMvc mvc;

    protected final ObjectMapper om = new ObjectMapper();

    private static final String AUTH = "Authorization";

    @BeforeEach
    void setUpMockMvc() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(springSecurityFilterChain)
                .build();
    }

    /** Business fixtures explicitly complete the real email confirmation before operating. */
    protected String registrar(String nombreTaller, String email) throws Exception {
        String token = registrarSinVerificar(nombreTaller, email);
        verificarEmail(email);
        return token;
    }

    /** Registration returns a preview session until its email is confirmed. */
    protected String registrarSinVerificar(String nombreTaller, String email) throws Exception {
        String body = json(Map.of(
                "nombreTaller", nombreTaller,
                "telefonoTaller", "1100000000",
                "nombreAdmin", "Admin",
                "email", email,
                "password", "secret123",
                "documentosAceptados", documentosPublicados()));
        String resp = mvc.perform(post("/api/auth/register").contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return token(resp);
    }

    /** What the checkbox of the form accepts: the published documents, none on a schema without migrations. */
    private List<Long> documentosPublicados() throws Exception {
        List<Long> ids = new ArrayList<>();
        node(mvc.perform(get("/api/legales/documentos")).andExpect(status().isOk()))
                .forEach(documento -> ids.add(documento.get("id").asLong()));
        return ids;
    }

    protected void verificarEmail(String email) throws Exception {
        String verification = emails.ultimoToken(email);
        org.assertj.core.api.Assertions.assertThat(verification).as("verification email for %s", email).isNotBlank();
        mvc.perform(post("/api/auth/verificar-email").contentType(APPLICATION_JSON)
                        .content(json(Map.of("token", verification))))
                .andExpect(status().isOk());
    }

    protected String login(String email, String password) throws Exception {
        String body = json(Map.of("email", email, "password", password));
        String resp = mvc.perform(post("/api/auth/login").contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return token(resp);
    }

    /** Sube el taller (dueño del token) a plan PRO, para probar funciones PRO. */
    protected void activarPro(String token) throws Exception {
        configurarSuscripcion(token, PlanType.PRO, EstadoSuscripcion.ACTIVA);
    }

    /** Configura explícitamente plan y estado para probar la matriz de entitlement. */
    protected void configurarSuscripcion(
            String token, PlanType plan, EstadoSuscripcion estado) throws Exception {
        long tallerId = tallerIdFromToken(token);
        Suscripcion s = suscripcionRepository.findByTallerId(tallerId).orElseThrow();
        s.setPlan(plan);
        s.setEstado(estado);
        if (plan == PlanType.PRO && estado == EstadoSuscripcion.ACTIVA) {
            establishSyntheticPaidTerm(s, fixtureClock.instant());
        }
        suscripcionRepository.save(s);
    }

    /** Coherent synthetic approval fixture for read-time expiry contracts. */
    protected Suscripcion configurePaidProTerm(String token, Instant actualApprovedAt) throws Exception {
        var subscription = suscripcionRepository.findByTallerId(tallerIdFromToken(token)).orElseThrow();
        subscription.setPlan(PlanType.PRO);
        subscription.setEstado(EstadoSuscripcion.ACTIVA);
        establishSyntheticPaidTerm(subscription, actualApprovedAt);
        return suscripcionRepository.save(subscription);
    }

    /** Explicit synthetic paid proof, not authorization inferred from plan/status flags. */
    private void establishSyntheticPaidTerm(Suscripcion subscription, Instant actualApprovedAt) {
        var now = fixtureClock.instant();
        if (actualApprovedAt == null || actualApprovedAt.isAfter(now)) {
            throw new IllegalArgumentException("A synthetic actual approval must be present and nonfuture");
        }
        actualApprovedAt = actualApprovedAt.truncatedTo(ChronoUnit.MICROS);
        var link = providerLinks.findFirstBySuscripcionIdAndCurrentTrueOrderByIdDesc(subscription.getId()).orElse(null);
        if (link == null) {
            String identity = UUID.randomUUID().toString();
            link = providerLinks.saveAndFlush(SubscriptionProviderLink.builder()
                    .suscripcion(subscription).provider("MERCADO_PAGO")
                    .externalSubscriptionId("fixture_pre_" + identity).externalReference("fixture_ref_" + identity)
                    .idempotencyKey("fixture_" + identity).status("authorized").current(true)
                    .createdAt(now).updatedAt(now).build());
        }
        String paymentId = UUID.randomUUID().toString();
        subscriptionPayments.saveAndFlush(SubscriptionPayment.builder()
                .suscripcion(subscription).provider("MERCADO_PAGO").providerLink(link)
                .externalAuthorizedPaymentId("fixture_invoice_" + paymentId)
                .externalPaymentId("fixture_payment_" + paymentId)
                .amount(fixturePaymentProperties.getAmount()).currency(fixturePaymentProperties.getCurrency())
                .invoiceStatus("processed").paymentStatus("approved").statusDetail("accredited")
                .approvedAt(actualApprovedAt).createdAt(now).updatedAt(now).build());
        subscription.setMpPreapprovalId(link.getExternalSubscriptionId());
        subscription.setMpExternalReference(link.getExternalReference());
        subscription.setProPaidProviderLink(link);
        subscription.setProPaidThrough(actualApprovedAt.atZone(ZoneOffset.UTC).plusMonths(1).toInstant());
    }

    // ---- HTTP helpers (autenticados) ----

    protected ResultActions authGet(String url, String token) throws Exception {
        return mvc.perform(get(url).header(AUTH, bearer(token)));
    }

    protected ResultActions authPost(String url, String token, String body) throws Exception {
        return mvc.perform(post(url).header(AUTH, bearer(token)).contentType(APPLICATION_JSON).content(body));
    }

    protected ResultActions authPost(String url, String token) throws Exception {
        return mvc.perform(post(url).header(AUTH, bearer(token)));
    }

    protected ResultActions authPut(String url, String token, String body) throws Exception {
        return mvc.perform(put(url).header(AUTH, bearer(token)).contentType(APPLICATION_JSON).content(body));
    }

    protected ResultActions authPatch(String url, String token, String body) throws Exception {
        return mvc.perform(patch(url).header(AUTH, bearer(token)).contentType(APPLICATION_JSON).content(body));
    }

    protected ResultActions authDelete(String url, String token) throws Exception {
        return mvc.perform(delete(url).header(AUTH, bearer(token)));
    }

    /**
     * Fija el precio final de una orden (entregar lo exige). Conserva el resto de los datos que
     * el PUT reescribe: equipo, descripción y precio estimado.
     */
    protected void fijarPrecioFinal(String token, long reparacionId, int precioFinal) throws Exception {
        JsonNode actual = node(authGet("/api/reparaciones/" + reparacionId, token).andExpect(status().isOk()));
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("equipoId", actual.get("equipoId").asLong());
        body.put("descripcionProblema", actual.get("descripcionProblema").asText());
        if (!actual.get("precioEstimado").isNull()) {
            body.put("precioEstimado", actual.get("precioEstimado").decimalValue());
        }
        body.put("precioFinal", precioFinal);
        authPut("/api/reparaciones/" + reparacionId, token, json(body)).andExpect(status().isOk());
    }

    // ---- JSON helpers ----

    protected String json(Object value) throws Exception {
        return om.writeValueAsString(value);
    }

    protected JsonNode node(ResultActions actions) throws Exception {
        return om.readTree(actions.andReturn().getResponse().getContentAsString());
    }

    protected long idOf(ResultActions actions) throws Exception {
        return node(actions).get("id").asLong();
    }

    private String token(String authResponse) throws Exception {
        return om.readTree(authResponse).get("token").asText();
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }

    protected long tallerIdFromToken(String jwt) throws Exception {
        String payload = new String(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]));
        return om.readTree(payload).get("tallerId").asLong();
    }
}
