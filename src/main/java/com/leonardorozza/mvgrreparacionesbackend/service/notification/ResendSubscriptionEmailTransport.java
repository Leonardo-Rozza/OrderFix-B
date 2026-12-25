package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.observability.HiddenFailure;
import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryGuard;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryOutcome;
import com.leonardorozza.mvgrreparacionesbackend.service.email.ResendEmailClient;
import com.leonardorozza.mvgrreparacionesbackend.service.email.SubscriptionEmailTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.net.URI;

/** Fenced HTTPS adapter: one attempt, no lookup, no retry. */
@Service
@ConditionalOnProperty(name = {"mail.enabled", "ordenfix.suscripciones.email.enabled"}, havingValue = "true")
public final class ResendSubscriptionEmailTransport implements SubscriptionEmailTransport {
    private static final Logger LOG = LoggerFactory.getLogger(ResendSubscriptionEmailTransport.class);
    private final ObjectProvider<ResendEmailClient> provider;
    private final String from;
    private final String publicUrl;
    private final SubscriptionEmailSettings settings;
    private final EmailDeliveryGuard guard;

    public ResendSubscriptionEmailTransport(ObjectProvider<ResendEmailClient> provider,
            @Value("${mail.from:}") String from, @Value("${app.public-url:http://localhost:5173}") String publicUrl,
            SubscriptionEmailSettings settings, EmailDeliveryGuard guard) {
        this.provider = provider;
        this.from = from;
        this.publicUrl = publicUrl;
        this.settings = settings;
        this.guard = guard;
    }

    @Override
    public Result send(Request request, Permit permit) {
        if (blocked()) return finish(Result.DISABLED, EmailDeliveryOutcome.DISABLED);
        ResendEmailClient client;
        ResendEmailClient.Prepared prepared;
        try {
            var content = SubscriptionEmailTemplate.render(request.notice(), planUrl(publicUrl));
            if (!permitted(permit)) return finish(Result.PRE_SEND_FAILURE, EmailDeliveryOutcome.PRE_SEND_FAILURE);
            client = provider.getIfAvailable();
            if (client == null) return finish(Result.PRE_SEND_FAILURE, EmailDeliveryOutcome.PRE_SEND_FAILURE);
            prepared = client.prepare(new ResendEmailClient.Message(from, request.recipient(),
                    content.subject(), content.plainText(), content.html()));
        } catch (Exception beforeSend) {
            LOG.warn("Email could not be prepared. Cause: {}", FailureCause.of(beforeSend));
            return finish(Result.PRE_SEND_FAILURE, EmailDeliveryOutcome.PRE_SEND_FAILURE);
        }
        if (blocked()) return finish(Result.DISABLED, EmailDeliveryOutcome.DISABLED);
        final EmailDeliveryGuard.Admission admission;
        try { admission = guard.reserve(request.recipient(), EmailDeliveryGuard.Channel.SUBSCRIPTION); }
        catch (RuntimeException unavailable) {
            HiddenFailure.note("Reservar el envío de un email", unavailable);
            return finish(Result.PRE_SEND_FAILURE, EmailDeliveryOutcome.UNAVAILABLE);
        }
        if (admission == null || !admission.admitted()) return finish(Result.PRE_SEND_FAILURE, denial(admission));
        // Admission may wait for a database lock: recheck the event authorization afterwards.
        if (!permitted(permit)) return finish(Result.PRE_SEND_FAILURE, EmailDeliveryOutcome.PRE_SEND_FAILURE);
        try {
            if (!guard.consume(admission.permit(), request.recipient())) {
                return finish(Result.PRE_SEND_FAILURE, EmailDeliveryOutcome.UNAVAILABLE);
            }
        } catch (RuntimeException unavailable) {
            HiddenFailure.note("Reservar el envío de un email", unavailable);
            return finish(Result.PRE_SEND_FAILURE, EmailDeliveryOutcome.UNAVAILABLE);
        }
        try {
            if (client.send(prepared) == ResendEmailClient.Result.ACCEPTED) {
                return finish(Result.ACCEPTED, EmailDeliveryOutcome.ACCEPTED);
            }
            return finish(Result.UNCERTAIN, EmailDeliveryOutcome.UNCERTAIN);
        } catch (Exception possiblyAccepted) {
            HiddenFailure.note("Enviar un email", possiblyAccepted);
            return finish(Result.UNCERTAIN, EmailDeliveryOutcome.UNCERTAIN);
        }
    }

    private Result finish(Result result, EmailDeliveryOutcome outcome) {
        guard.record(EmailDeliveryGuard.Channel.SUBSCRIPTION, outcome);
        return result;
    }

    private static EmailDeliveryOutcome denial(EmailDeliveryGuard.Admission admission) {
        if (admission == null || admission.reason() == null) return EmailDeliveryOutcome.UNAVAILABLE;
        return switch (admission.reason()) {
            case DISABLED -> EmailDeliveryOutcome.DISABLED;
            case DAILY_LIMIT -> EmailDeliveryOutcome.DAILY_LIMIT;
            case COOLDOWN -> EmailDeliveryOutcome.COOLDOWN;
            default -> EmailDeliveryOutcome.UNAVAILABLE;
        };
    }

    private boolean blocked() {
        return !settings.active() || TransactionSynchronizationManager.isActualTransactionActive();
    }

    private static boolean permitted(Permit permit) {
        try {
            return permit != null && permit.allows();
        } catch (Exception refusedOrUnknown) {
            return false;
        }
    }

    static String planUrl(String base) {
        if (base == null || base.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid plan origin");
        URI uri = URI.create(base);
        String host = uri.getHost();
        boolean loopback = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "[::1]".equals(host);
        if (host == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !(uri.getRawPath().isEmpty() || "/".equals(uri.getRawPath()))
                || !("https".equalsIgnoreCase(uri.getScheme()) || (loopback && "http".equalsIgnoreCase(uri.getScheme()))))
            throw new IllegalArgumentException("Invalid plan origin");
        return base.replaceFirst("/$", "") + "/planes";
    }
}
