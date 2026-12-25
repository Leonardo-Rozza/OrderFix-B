package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Objects;
import static com.leonardorozza.mvgrreparacionesbackend.service.notification.RepairReadyEmailStore.Outcome;

/** Internal single-attempt worker. No scheduler, HTTP entry point or automatic ambiguous resend. */
@Service
public final class RepairReadyEmailWorker {
    private static final Logger LOG = LoggerFactory.getLogger(RepairReadyEmailWorker.class);
    private final RepairReadyEmailStore store;
    private final ObjectProvider<RepairReadyEmailTransport> provider;
    private final boolean captureEnabled;
    private final boolean mailEnabled;
    private final boolean deliveryEnabled;
    private final String quarantine;

    public RepairReadyEmailWorker(RepairReadyEmailStore store, ObjectProvider<RepairReadyEmailTransport> provider,
            @Value("${ordenfix.reparaciones.email.enabled:false}") boolean captureEnabled,
            @Value("${mail.enabled:false}") boolean mailEnabled,
            @Value("${ordenfix.reparaciones.email.delivery-enabled:false}") boolean deliveryEnabled,
            @Value("${ordenfix.recovery.quarantine:false}") String quarantine) {
        this.store = Objects.requireNonNull(store);
        this.provider = Objects.requireNonNull(provider);
        this.captureEnabled = captureEnabled;
        this.mailEnabled = mailEnabled;
        this.deliveryEnabled = deliveryEnabled;
        this.quarantine = quarantine;
    }

    /** True means one durable attempt was handled, not that the provider accepted or an inbox received it. */
    public boolean runNext() {
        if (blocked()) return false;
        RepairReadyEmailTransport transport;
        try { transport = provider.getIfAvailable(); }
        catch (RuntimeException unavailable) {
            LOG.warn("Repair-ready email transport is not available. Cause: {}", FailureCause.of(unavailable));
            return false;
        }
        if (transport == null || blocked()) return false;
        RepairReadyEmailStore.Claim claim;
        try {
            store.recoverExpired();
            claim = store.claimNext();
        } catch (RuntimeException unknownCommit) {
            LOG.warn("Repair-ready email queue could not be read. Cause: {}", FailureCause.of(unknownCommit));
            // A durable EN_CURSO row may already exist. No send, rollback assumption or compensating write.
            return false;
        }
        if (claim == null) return false;
        Outcome outcome;
        RepairReadyEmailTransport.Request request;
        try { request = store.target(claim); }
        catch (RuntimeException noAuthorization) {
            LOG.warn("Repair-ready email recipient could not be read. Cause: {}", FailureCause.of(noAuthorization));
            request = null;
        }
        if (request == null || blocked()) outcome = Outcome.PRE_SEND_FAILURE;
        else if (request.recipient() == null || request.recipient().isBlank()) outcome = Outcome.MISSING_EMAIL;
        else {
            var prepared = request;
            try {
                var result = transport.send(prepared, () -> !blocked() && store.permits(claim, prepared));
                outcome = result == null ? Outcome.UNCERTAIN : switch (result) {
                    case ACCEPTED -> Outcome.ACCEPTED;
                    case PRE_SEND_FAILURE, DISABLED -> Outcome.PRE_SEND_FAILURE;
                    case UNCERTAIN -> Outcome.UNCERTAIN;
                };
            } catch (RuntimeException possiblyAccepted) {
                LOG.warn("Repair-ready email may not have been sent. Cause: {}", FailureCause.of(possiblyAccepted));
                outcome = Outcome.UNCERTAIN;
            }
        }
        try { store.acknowledge(claim, outcome); }
        catch (RuntimeException unknownAck) {
            LOG.warn("Repair-ready email result could not be saved. Cause: {}", FailureCause.of(unknownAck));
            // ACK may have committed. Never send again or overwrite with a compensating uncertainty ACK.
        }
        return true;
    }

    private boolean blocked() {
        return !captureEnabled || !mailEnabled || !deliveryEnabled || !"false".equals(quarantine)
                || TransactionSynchronizationManager.isActualTransactionActive();
    }
}
