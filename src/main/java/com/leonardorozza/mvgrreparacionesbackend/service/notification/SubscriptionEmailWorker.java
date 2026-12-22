package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** One durable attempt. An ambiguous send is never repeated. */
@Service
public class SubscriptionEmailWorker {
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
        catch (RuntimeException unavailable) { return false; }
        if (transport == null) return false;
        SubscriptionEmailStore.Claim claim;
        try {
            store.settle();
            claim = store.claimNext();
        } catch (RuntimeException unknownCommit) {
            return false;
        }
        if (claim == null) return false;
        var outcome = deliver(transport, claim);
        try { store.acknowledge(claim, outcome); }
        catch (RuntimeException unknownAck) {
            // The acknowledgement may have committed. Never send again; the lease ends as INCIERTO.
        }
        return true;
    }

    private SubscriptionEmailStore.Outcome deliver(SubscriptionEmailTransport transport,
                                                   SubscriptionEmailStore.Claim claim) {
        SubscriptionEmailStore.Target target;
        try { target = store.target(claim); }
        catch (RuntimeException noAuthorization) { target = null; }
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
            return SubscriptionEmailStore.Outcome.UNCERTAIN;
        }
    }

    private boolean blocked() {
        return !settings.active() || TransactionSynchronizationManager.isActualTransactionActive();
    }
}
