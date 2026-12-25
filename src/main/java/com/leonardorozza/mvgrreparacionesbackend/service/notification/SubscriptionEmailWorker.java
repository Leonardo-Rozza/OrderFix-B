package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** One durable attempt. An ambiguous send is never repeated. */
@Service
public class SubscriptionEmailWorker {
    private static final Logger LOG = LoggerFactory.getLogger(SubscriptionEmailWorker.class);
    private final SubscriptionEmailStore store;
    private final ObjectProvider<SubscriptionEmailTransport> provider;
    private final SubscriptionEmailSettings settings;

    public SubscriptionEmailWorker(SubscriptionEmailStore store,
            ObjectProvider<SubscriptionEmailTransport> provider, SubscriptionEmailSettings settings) {
        this.store = store;
        this.provider = provider;
        this.settings = settings;
    }

    /** True means one event was handled, not that the provider accepted it. */
    public boolean runNext() {
        if (blocked()) return false;
        SubscriptionEmailTransport transport;
        try { transport = provider.getIfAvailable(); }
        catch (RuntimeException unavailable) {
            LOG.warn("Subscription email transport is not available. Cause: {}", FailureCause.of(unavailable));
            return false;
        }
        if (transport == null) return false;
        SubscriptionEmailStore.Claim claim;
        try {
            store.settle();
            claim = store.claimNext();
        } catch (RuntimeException unknownCommit) {
            LOG.warn("Subscription email queue could not be read. Cause: {}", FailureCause.of(unknownCommit));
            return false;
        }
        if (claim == null) return false;
        var outcome = deliver(transport, claim);
        try { store.acknowledge(claim, outcome); }
        catch (RuntimeException unknownAck) {
            LOG.warn("Subscription email result could not be saved. Cause: {}", FailureCause.of(unknownAck));
            // The acknowledgement may have committed. Never send again; the lease ends as INCIERTO.
        }
        return true;
    }

    private SubscriptionEmailStore.Outcome deliver(SubscriptionEmailTransport transport,
                                                   SubscriptionEmailStore.Claim claim) {
        SubscriptionEmailStore.Target target;
        try { target = store.target(claim); }
        catch (RuntimeException noAuthorization) {
            LOG.warn("Subscription email recipient could not be read. Cause: {}", FailureCause.of(noAuthorization));
            target = null;
        }
        if (target == null || blocked()) return SubscriptionEmailStore.Outcome.PRE_SEND_FAILURE;
        if (target.decision() == SubscriptionEmailStore.Decision.DISCARD) return SubscriptionEmailStore.Outcome.DISCARDED;
        if (target.decision() == SubscriptionEmailStore.Decision.NO_EMAIL) return SubscriptionEmailStore.Outcome.MISSING_EMAIL;
        var request = target.request();
        try {
            var result = transport.send(request, () -> !blocked() && store.permits(claim, request));
            if (result == null) return SubscriptionEmailStore.Outcome.UNCERTAIN;
            return switch (result) {
                case ACCEPTED -> SubscriptionEmailStore.Outcome.ACCEPTED;
                case PRE_SEND_FAILURE, DISABLED -> SubscriptionEmailStore.Outcome.PRE_SEND_FAILURE;
                case UNCERTAIN -> SubscriptionEmailStore.Outcome.UNCERTAIN;
            };
        } catch (RuntimeException possiblyAccepted) {
            LOG.warn("Subscription email may not have been sent. Cause: {}", FailureCause.of(possiblyAccepted));
            return SubscriptionEmailStore.Outcome.UNCERTAIN;
        }
    }

    private boolean blocked() {
        return !settings.active() || TransactionSynchronizationManager.isActualTransactionActive();
    }
}
