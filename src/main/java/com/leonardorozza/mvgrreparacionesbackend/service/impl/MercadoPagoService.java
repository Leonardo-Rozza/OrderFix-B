package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.PagoException;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.CheckoutResponseDto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoAuthorizedPaymentResponse;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoAuthorizedPaymentsSearchResponse;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoPreapprovalRequest;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoPreapprovalResponse;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.pago.mercadopago.MercadoPagoPaymentResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.List;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * Adaptador de Mercado Pago para suscripciones recurrentes.
 *
 * El checkout se prepara y persiste antes de llamar al proveedor, por lo que un timeout
 * puede reintentarse con la misma clave de idempotencia. Los webhooks se registran en una
 * inbox durable y las mutaciones de estado se aplican en transacciones separadas.
 */
@Service
@Slf4j
public class MercadoPagoService {

    private static final String TOPIC_PREAPPROVAL = "subscription_preapproval";
    private static final String TOPIC_AUTHORIZED_PAYMENT = "subscription_authorized_payment";
    private static final String TOPIC_PAYMENT = "payment";
    /**
     * Mercado Pago announces a payment seconds before its invoice can be read, while the workshop looks at the
     * return screen. After these, the ordinary retry schedule takes over.
     */
    private static final List<Duration> FIRST_RETRIES =
            List.of(Duration.ofSeconds(5), Duration.ofSeconds(10), Duration.ofSeconds(20));

    private final MercadoPagoProperties props;
    private final RestClient mercadoPagoRestClient;
    private final TenantService tenantService;
    private final MercadoPagoCheckoutStateService checkoutStateService;
    private final MercadoPagoSubscriptionStateService subscriptionStateService;
    private final PaymentEventInboxService eventInboxService;
    private final MercadoPagoResponseValidator responseValidator;
    private final MercadoPagoWebhookSignatureValidator signatureValidator;
    private final TaskExecutor eventTaskExecutor;
    private final TaskScheduler scheduler;
    private final MercadoPagoApprovedPaymentEvidenceClient approvalEvidenceClient;
    private final MercadoPagoPreapprovalClient preapprovalClient;

    public MercadoPagoService(MercadoPagoProperties props, RestClient restClient, TenantService tenantService,
                              MercadoPagoCheckoutStateService checkoutStateService,
                              MercadoPagoSubscriptionStateService subscriptionStateService,
                              PaymentEventInboxService inboxService, MercadoPagoResponseValidator validator,
                              MercadoPagoWebhookSignatureValidator signatureValidator, TaskExecutor executor,
                              TaskScheduler scheduler) {
        this(props, restClient, tenantService, checkoutStateService, subscriptionStateService, inboxService,
                validator, signatureValidator, executor, scheduler,
                new MercadoPagoApprovedPaymentEvidenceClient(props, restClient, validator),
                new MercadoPagoPreapprovalClient(props, restClient, validator));
    }

    @Autowired
    public MercadoPagoService(
            MercadoPagoProperties props,
            @Qualifier("mercadoPagoRestClient") RestClient mercadoPagoRestClient,
            TenantService tenantService,
            MercadoPagoCheckoutStateService checkoutStateService,
            MercadoPagoSubscriptionStateService subscriptionStateService,
            PaymentEventInboxService eventInboxService,
            MercadoPagoResponseValidator responseValidator,
            MercadoPagoWebhookSignatureValidator signatureValidator,
            @Qualifier("applicationTaskExecutor") TaskExecutor eventTaskExecutor,
            TaskScheduler scheduler,
            MercadoPagoApprovedPaymentEvidenceClient approvalEvidenceClient,
            MercadoPagoPreapprovalClient preapprovalClient) {
        this.props = props;
        this.mercadoPagoRestClient = mercadoPagoRestClient;
        this.tenantService = tenantService;
        this.checkoutStateService = checkoutStateService;
        this.subscriptionStateService = subscriptionStateService;
        this.eventInboxService = eventInboxService;
        this.responseValidator = responseValidator;
        this.signatureValidator = signatureValidator;
        this.eventTaskExecutor = eventTaskExecutor;
        this.scheduler = scheduler;
        this.approvalEvidenceClient = approvalEvidenceClient;
        this.preapprovalClient = preapprovalClient;
    }

    public CheckoutResponseDto crearCheckoutSuscripcion() {
        requireCheckoutEnabled();

        Long tallerId = tenantService.currentTallerId();
        MercadoPagoCheckoutStateService.CheckoutPreparation preparation =
                checkoutStateService.prepare(tallerId);
        if (preparation.outdated()) {
            retireOutdatedCheckout(tallerId);
            preparation = checkoutStateService.prepare(tallerId);
            if (preparation.outdated()) throw new PagoException("Las condiciones cambiaron recién. Probá de nuevo.");
        }
        if (preparation.existing()) {
            checkoutStateService.requireCheckoutDelivery(tallerId, preparation.linkId());
            return preparation.existingResponse();
        }

        MercadoPagoPreapprovalRequest request = new MercadoPagoPreapprovalRequest(
                props.getReason(),
                new MercadoPagoPreapprovalRequest.AutoRecurring(
                        1, "months", preparation.price().amount(), preparation.price().currency(),
                        preparation.firstCharge() == null ? null
                                : preparation.firstCharge().truncatedTo(ChronoUnit.MILLIS).toString()),
                props.getBackUrl(),
                preparation.payerEmail(),
                "pending",
                preparation.externalReference());

        MercadoPagoPreapprovalResponse response;
        try {
            response = mercadoPagoRestClient.post()
                    .uri("/preapproval")
                    .header(HttpHeaders.AUTHORIZATION, bearerToken())
                    .header("X-Idempotency-Key", preparation.idempotencyKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(MercadoPagoPreapprovalResponse.class);
        } catch (RestClientException ex) {
            checkoutStateService.markAttemptFailed(preparation.linkId());
            logProviderFailure("crear preapproval", null, ex);
            throw new PagoException(
                    "No pudimos abrir el pago de Mercado Pago. Probá de nuevo: no se genera un cobro duplicado.", ex);
        }

        try {
            responseValidator.validateCreatedPreapproval(response, preparation.externalReference(), preparation.price());
        } catch (PagoException ex) {
            checkoutStateService.markAttemptFailed(preparation.linkId());
            throw ex;
        }
        CheckoutResponseDto result = checkoutStateService.complete(preparation.linkId(), response);
        checkoutStateService.requireCheckoutDelivery(tallerId, preparation.linkId());
        log.info("Checkout de suscripción creado para taller {}.", tallerId);
        return result;
    }

    public void procesarNotificacion(String type, String dataId) {
        procesarNotificacion(type, dataId, null, null);
    }

    public void procesarNotificacion(
            String type,
            String dataId,
            String providerEventId,
            String requestId) {
        if (!props.isEnabled()) {
            log.debug("Webhook MP ignorado porque la integración está deshabilitada.");
            return;
        }
        String topic = normalizeTopic(type);
        if (dataId == null || dataId.isBlank()) {
            log.warn("Webhook MP firmado sin identificador de recurso; se ignora.");
            return;
        }

        PaymentEventInboxService.EventClaim claim = eventInboxService.register(
                topic, dataId.trim(), providerEventId, requestId, props.getWebhookMaxAttempts());
        if (!claim.shouldProcess()) {
            log.debug("Webhook MP duplicado o ya procesado (eventId={}).", claim.eventId());
            return;
        }
        dispatchClaim(claim);
    }

    public void retryPersistedEvent(Long eventId) {
        PaymentEventInboxService.EventClaim claim = eventInboxService.claimRetry(
                eventId, props.getWebhookMaxAttempts());
        if (claim.shouldProcess()) {
            processClaim(claim);
        }
    }

    /**
     * Corrige eventos perdidos consultando tanto el estado del preapproval como sus facturas.
     * Cada vínculo registra el último resultado para que el lote avance aun ante fallas parciales.
     */
    public void reconcileCurrentSubscriptions() {
        if (!props.isEnabled()) {
            return;
        }
        List<String> subscriptions = subscriptionStateService.reconciliationCandidates(
                props.getReconciliationBatchSize());
        if (!subscriptions.isEmpty()) {
            log.info("Conciliando {} suscripciones de Mercado Pago.", subscriptions.size());
        }
        for (int index = 0; index < subscriptions.size(); index++) {
            if (index > 0 && !pauseBetweenSubscriptions()) return;
            String preapprovalId = subscriptions.get(index);
            try {
                subscriptionStateService.markReconciliationStarted(preapprovalId);
                processPreapproval(preapprovalId);
                processAuthorizedPaymentsForSubscription(preapprovalId);
                applyDuePriceChange(preapprovalId);
                subscriptionStateService.markReconciliationSucceeded(preapprovalId);
            } catch (RuntimeException ex) {
                try {
                    subscriptionStateService.markReconciliationFailed(preapprovalId, ex);
                } catch (RuntimeException stateFailure) {
                    log.warn("No se pudo registrar el fallo de conciliación de la suscripción MP {} (causa: {}).",
                            shortId(preapprovalId), FailureCause.of(stateFailure));
                }
                log.warn("Conciliación MP incompleta para la suscripción {}; se reintentará (causa: {}).",
                        shortId(preapprovalId), FailureCause.of(ex));
                if (isRequestLimit(ex)) {
                    // The ones left keep their place: the next cycle starts with them.
                    log.warn("Mercado Pago limitó las consultas; quedan {} suscripciones para la próxima conciliación.",
                            subscriptions.size() - index - 1);
                    return;
                }
            }
        }
    }

    private boolean pauseBetweenSubscriptions() {
        try {
            Thread.sleep(props.getReconciliationPause());
            return true;
        } catch (InterruptedException shuttingDown) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static boolean isRequestLimit(RuntimeException failure) {
        return failure.getCause() instanceof HttpClientErrorException.TooManyRequests;
    }

    public void cancelarSuscripcion() {
        Long tallerId = tenantService.currentTallerId();
        MercadoPagoSubscriptionStateService.CancellationState state =
                subscriptionStateService.cancellationState(tallerId);

        if (state.alreadyCanceled()) {
            return;
        }

        boolean hasRemotePreapproval = state.preapprovalId() != null
                && !state.preapprovalId().isBlank();
        if (hasRemotePreapproval && !props.isEnabled()) {
            throw new PagoException("Mercado Pago está deshabilitado por el momento, así que no pudimos cancelar "
                    + "la renovación. Tu plan sigue igual.");
        }
        if (hasRemotePreapproval) {
            cancelRemote(state);
        }

        subscriptionStateService.applyLocalCancellation(tallerId, state);
        log.info("Cancelación de renovación confirmada para el taller {}.", tallerId);
    }

    private void cancelRemote(MercadoPagoSubscriptionStateService.CancellationState state) {
        boolean confirmed;
        try {
            confirmed = state.linkId() != null && state.externalReference() != null
                    && !state.externalReference().isBlank()
                    && preapprovalClient.cancel(state.preapprovalId(), state.externalReference());
        } catch (PagoException | RestClientException unavailable) {
            // No cause: provider details must not reach the response.
            log.warn("Cancelación MP sin confirmar para la suscripción {} (causa: {}).",
                    shortId(state.preapprovalId()), FailureCause.of(unavailable));
            confirmed = false;
        }
        if (!confirmed) {
            throw new PagoException("No pudimos confirmar la cancelación en Mercado Pago. Tu plan sigue igual: "
                    + "probá de nuevo en unos minutos.");
        }
    }

    /** The workshop never paid it. If it did just now, that subscription wins and nothing is cancelled. */
    private void retireOutdatedCheckout(Long tallerId) {
        var state = subscriptionStateService.cancellationState(tallerId);
        var remote = preapprovalClient.read(state.preapprovalId(), state.externalReference());
        if (!"pending".equalsIgnoreCase(remote.status())
                && !MercadoPagoPreapprovalClient.isCancelled(remote.status())) {
            subscriptionStateService.applyPreapproval(state.preapprovalId(), remote);
            throw new ConflictException(
                    "Mercado Pago ya está procesando tu suscripción. Esperá unos minutos y volvé a mirar tu plan.");
        }
        if (!MercadoPagoPreapprovalClient.isCancelled(remote.status())) cancelRemote(state);
        subscriptionStateService.applyLocalCancellation(tallerId, state);
    }

    /** The founder months are paid: from the next charge generated on, the regular price. Retried every cycle. */
    private void applyDuePriceChange(String preapprovalId) {
        var due = subscriptionStateService.duePriceChange(preapprovalId).orElse(null);
        if (due == null) return;
        var response = preapprovalClient.changeAmount(preapprovalId, due.externalReference(), due.regularAmount());
        subscriptionStateService.applyPreapproval(preapprovalId, response);
        if (response.autoRecurring().transactionAmount().compareTo(due.regularAmount()) != 0) {
            throw new PagoException("Mercado Pago no aplicó el precio habitual de la suscripción.");
        }
    }

    public boolean firmaWebhookValida(String dataId, String xSignature, String xRequestId) {
        return signatureValidator.isValid(dataId, xSignature, xRequestId);
    }

    private void processClaim(PaymentEventInboxService.EventClaim claim) {
        try {
            switch (claim.eventType()) {
                case TOPIC_PREAPPROVAL -> processPreapproval(claim.dataId());
                case TOPIC_AUTHORIZED_PAYMENT -> processAuthorizedPayment(claim.dataId());
                case TOPIC_PAYMENT -> {
                    var ignored = processPayment(claim.dataId());
                    if (ignored.isPresent()) {
                        eventInboxService.markIgnored(claim.eventId(), ignored.get());
                        return;
                    }
                }
                default -> {
                    eventInboxService.markIgnored(claim.eventId(), "Tópico no soportado");
                    return;
                }
            }
            eventInboxService.markProcessed(claim.eventId());
        } catch (RuntimeException ex) {
            recordFailure(claim, ex);
        }
    }

    private void dispatchClaim(PaymentEventInboxService.EventClaim claim) {
        try {
            eventTaskExecutor.execute(() -> processClaim(claim));
        } catch (RuntimeException ex) {
            recordFailure(claim, ex);
        }
    }

    private void recordFailure(PaymentEventInboxService.EventClaim claim, RuntimeException failure) {
        int attempts = eventInboxService.markFailed(claim.eventId(), failure);
        if (attempts >= props.getWebhookMaxAttempts()) {
            log.error("Evento MP {} agotó sus intentos y queda sin procesar (tipo={}, intentos={}, causa: {}).",
                    claim.eventId(), claim.eventType(), attempts, FailureCause.of(failure));
        } else {
            log.warn("Evento MP {} quedó pendiente de reintento (tipo={}, intentos={}, causa: {}).",
                    claim.eventId(), claim.eventType(), attempts, FailureCause.of(failure));
            retrySoon(claim.eventId(), attempts, failure);
        }
    }

    private void retrySoon(Long eventId, int attempts, RuntimeException failure) {
        // More requests are the wrong answer to a request limit.
        if (attempts < 1 || attempts > FIRST_RETRIES.size()
                || isRequestLimit(failure)) return;
        try {
            scheduler.schedule(() -> eventTaskExecutor.execute(() -> retryPersistedEvent(eventId)),
                    Instant.now().plus(FIRST_RETRIES.get(attempts - 1)));
        } catch (RuntimeException rejected) {
            log.debug("Reintento rápido del evento MP {} no programado; queda para el ciclo habitual.", eventId);
        }
    }

    /** Enough to find the subscription in Mercado Pago; the redactor would hide the whole identifier. */
    private static String shortId(String id) {
        return id == null || id.length() <= 8 ? id : id.substring(0, 8) + "…";
    }

    private void processPreapproval(String dataId) {
        MercadoPagoPreapprovalResponse response;
        try {
            response = mercadoPagoRestClient.get()
                    .uri("/preapproval/{id}", dataId)
                    .header(HttpHeaders.AUTHORIZATION, bearerToken())
                    .retrieve()
                    .body(MercadoPagoPreapprovalResponse.class);
        } catch (RestClientException ex) {
            logProviderFailure("consultar preapproval", dataId, ex);
            throw new PagoException("No se pudo consultar la suscripción en Mercado Pago.", ex);
        }
        subscriptionStateService.applyPreapproval(dataId, response);
    }

    private void processAuthorizedPayment(String dataId) {
        MercadoPagoAuthorizedPaymentResponse response;
        try {
            response = mercadoPagoRestClient.get()
                    .uri("/authorized_payments/{id}", dataId)
                    .header(HttpHeaders.AUTHORIZATION, bearerToken())
                    .retrieve()
                    .body(MercadoPagoAuthorizedPaymentResponse.class);
        } catch (RestClientException ex) {
            logProviderFailure("consultar factura recurrente", dataId, ex);
            throw new PagoException("No se pudo consultar el cobro recurrente en Mercado Pago.", ex);
        }
        if (response == null || response.id() == null || !response.id().equals(dataId)) {
            throw new PagoException("La factura recurrente no coincide con el identificador solicitado.");
        }
        if (wasCharged(response)) applyPaymentObservation(response, null);
    }

    /** Mercado Pago lists the next charge as scheduled before it has a payment; there is nothing to apply yet. */
    private boolean wasCharged(MercadoPagoAuthorizedPaymentResponse invoice) {
        return invoice == null || invoice.payment() != null || !"scheduled".equalsIgnoreCase(invoice.status());
    }

    /** @return why there is nothing to apply, empty once applied */
    private Optional<String> processPayment(String dataId) {
        MercadoPagoPaymentResponse payment = readActualPayment(dataId);
        if (payment != null && payment.cardValidation()) {
            return Optional.of("Validación de tarjeta sin cobro");
        }
        if (!responseValidator.validatePayment(payment, dataId)) {
            return Optional.of("Pago ajeno a la cuenta configurada");
        }

        MercadoPagoAuthorizedPaymentsSearchResponse search;
        try {
            search = mercadoPagoRestClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/authorized_payments/search")
                            .queryParam("payment_id", dataId)
                            .build())
                    .header(HttpHeaders.AUTHORIZATION, bearerToken())
                    .retrieve()
                    .body(MercadoPagoAuthorizedPaymentsSearchResponse.class);
        } catch (RestClientException ex) {
            logProviderFailure("buscar factura por payment", dataId, ex);
            throw new PagoException(
                    "No se pudo vincular el pago con su factura recurrente en Mercado Pago.", ex);
        }
        if (search == null || search.results() == null || search.results().size() != 1) {
            throw new PagoException(
                    "Mercado Pago todavía no informó una factura recurrente única para el pago.");
        }

        MercadoPagoAuthorizedPaymentResponse invoice = search.results().getFirst();
        responseValidator.validatePaymentInvoice(payment, invoice);
        applyPaymentObservation(invoice, payment);
        return Optional.empty();
    }

    private void applyPaymentObservation(MercadoPagoAuthorizedPaymentResponse invoice,
                                         MercadoPagoPaymentResponse fetched) {
        var captured = subscriptionStateService.paymentContext(invoice.id(), invoice);
        String paymentId = invoice.payment().id();
        MercadoPagoPaymentResponse actual = fetched == null ? readActualPayment(paymentId) : fetched;
        if (!responseValidator.validatePayment(actual, paymentId)) {
            throw new PagoException("El pago informado no pertenece a la cuenta configurada.");
        }
        responseValidator.validatePaymentInvoice(actual, invoice);
        if (actual.externalReference() != null && !actual.externalReference().equals(captured.externalReference())) {
            throw new PagoException("El pago informado no pertenece a la suscripción esperada.");
        }
        MercadoPagoApprovedPaymentEvidenceClient.ApprovedPaymentEvidence evidence = null;
        BigDecimal refunded = actual.transactionAmountRefunded();
        if ("approved".equalsIgnoreCase(actual.status()) && (refunded == null || refunded.signum() == 0)) {
            evidence = approvalEvidenceClient.verify(invoice, actual, invoice.id(),
                    captured.preapprovalId(), captured.externalReference(), captured.price());
        }
        var currentInvoice = mergeCurrentPaymentState(invoice, actual);
        subscriptionStateService.applyAuthorizedPayment(currentInvoice.id(), currentInvoice, captured, evidence);
        stopRenewalAfterRefund(captured.tallerId());
    }

    /** A month given back in full is not charged again. If Mercado Pago does not confirm it, the notice is retried. */
    private void stopRenewalAfterRefund(Long tallerId) {
        var renewal = subscriptionStateService.renewalToStopAfterRefund(tallerId).orElse(null);
        if (renewal == null) return;
        cancelRemote(renewal);
        subscriptionStateService.applyLocalCancellation(tallerId, renewal);
        log.info("Renovación del taller {} cancelada por el reembolso de su último cobro.", tallerId);
    }

    private MercadoPagoPaymentResponse readActualPayment(String paymentId) {
        if (paymentId == null || !paymentId.matches("[A-Za-z0-9_-]{1,255}")) {
            throw new PagoException("El identificador del pago informado no es válido.");
        }
        try {
            return mercadoPagoRestClient.get().uri("/v1/payments/{id}", paymentId)
                    .header(HttpHeaders.AUTHORIZATION, bearerToken()).retrieve()
                    .onStatus(status -> !status.is2xxSuccessful(), (request, response) -> {
                        log.error("Fallo MP al consultar pago (status={}).", response.getStatusCode().value());
                        throw new PagoException("No se pudo consultar el pago de la suscripción.");
                    }).body(MercadoPagoPaymentResponse.class);
        } catch (RestClientException failure) {
            logProviderFailure("consultar pago", paymentId, failure);
            throw new PagoException("No se pudo consultar el pago de la suscripción.");
        }
    }

    private MercadoPagoAuthorizedPaymentResponse mergeCurrentPaymentState(
            MercadoPagoAuthorizedPaymentResponse invoice,
            MercadoPagoPaymentResponse payment) {
        String effectiveStatus = payment.status();
        BigDecimal refunded = payment.transactionAmountRefunded();
        if ("approved".equalsIgnoreCase(effectiveStatus)
                && refunded != null && refunded.signum() > 0) {
            effectiveStatus = refunded.compareTo(payment.transactionAmount()) >= 0
                    ? "refunded"
                    : "partially_refunded";
        }
        OffsetDateTime lastModified = latest(invoice.lastModified(), payment.dateLastUpdated());
        return new MercadoPagoAuthorizedPaymentResponse(
                invoice.id(),
                invoice.preapprovalId(),
                invoice.externalReference(),
                invoice.currencyId(),
                invoice.transactionAmount(),
                invoice.status(),
                invoice.summarized(),
                invoice.retryAttempt(),
                invoice.debitDate(),
                invoice.dateCreated(),
                lastModified,
                new MercadoPagoAuthorizedPaymentResponse.Payment(
                        payment.id(), effectiveStatus, payment.statusDetail()));
    }

    private OffsetDateTime latest(OffsetDateTime first, OffsetDateTime second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return first.isAfter(second) ? first : second;
    }

    private void processAuthorizedPaymentsForSubscription(String preapprovalId) {
        // Mercado Pago answers 400 "Invalid value for limit" from 20 up; 12 is the page it uses by itself.
        final int pageSize = 12;
        int offset = 0;
        for (int page = 0; page < props.getReconciliationMaxPaymentPages(); page++) {
            MercadoPagoAuthorizedPaymentsSearchResponse response;
            try {
                int pageOffset = offset;
                response = mercadoPagoRestClient.get()
                        .uri(uriBuilder -> uriBuilder
                                .path("/authorized_payments/search")
                                .queryParam("preapproval_id", preapprovalId)
                                .queryParam("sort", "date_created")
                                .queryParam("criteria", "desc")
                                .queryParam("offset", pageOffset)
                                .queryParam("limit", pageSize)
                                .build())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken())
                        .retrieve()
                        .body(MercadoPagoAuthorizedPaymentsSearchResponse.class);
            } catch (RestClientException ex) {
                logProviderFailure("buscar facturas autorizadas", preapprovalId, ex);
                throw new PagoException("No se pudieron conciliar las facturas de Mercado Pago.", ex);
            }
            if (response == null || response.results() == null) {
                throw new PagoException("Respuesta inválida de Mercado Pago al conciliar facturas.");
            }
            response.results().stream().filter(this::wasCharged)
                    .forEach(invoice -> applyPaymentObservation(invoice, null));

            offset += response.results().size();
            Integer total = response.paging() == null ? null : response.paging().total();
            if (response.results().isEmpty() || total == null || offset >= total) {
                return;
            }
        }
    }

    private String normalizeTopic(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (normalized.contains(TOPIC_AUTHORIZED_PAYMENT)) {
            return TOPIC_AUTHORIZED_PAYMENT;
        }
        if (normalized.contains(TOPIC_PREAPPROVAL)
                || (normalized.contains("preapproval") && !normalized.contains("plan"))) {
            return TOPIC_PREAPPROVAL;
        }
        if (TOPIC_PAYMENT.equals(normalized) || "payments".equals(normalized)
                || normalized.startsWith("payment.")) {
            return TOPIC_PAYMENT;
        }
        return normalized.isBlank() ? "unknown" : normalized;
    }

    private void requireCheckoutEnabled() {
        if (!props.isEnabled()) {
            throw new PagoException("La contratación de PRO no está disponible por el momento.");
        }
        if (!props.isCheckoutEnabled()) {
            throw new PagoException("La contratación de PRO no está disponible por el momento.");
        }
    }

    private String bearerToken() {
        return "Bearer " + props.getAccessToken();
    }

    private void logProviderFailure(String operation, String resourceId, RestClientException ex) {
        if (ex instanceof RestClientResponseException responseException) {
            log.error("Fallo MP al {} (resourceId={}, status={}).",
                    operation, resourceId, responseException.getStatusCode().value());
        } else {
            log.error("Fallo de red MP al {} (resourceId={}, tipo={}).",
                    operation, resourceId, ex.getClass().getSimpleName());
        }
    }
}
