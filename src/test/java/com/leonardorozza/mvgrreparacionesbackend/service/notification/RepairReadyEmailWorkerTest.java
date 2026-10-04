package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RepairReadyEmailWorkerTest {
    @Test void disabledFlagsAndQuarantineNeverResolveTransportOrClaim() {
        for (int disabled = 0; disabled < 3; disabled++) {
            var store = mock(RepairReadyEmailStore.class);
            ObjectProvider<RepairReadyEmailTransport> provider = provider();
            var worker = new RepairReadyEmailWorker(store, provider, disabled != 0, disabled != 1, disabled != 2, "false");
            assertThat(worker.runNext()).isFalse();
            verifyNoInteractions(store, provider);
        }
        for (String quarantine : new String[] { "true", "unknown", "FALSE", "", null }) {
            var store = mock(RepairReadyEmailStore.class);
            ObjectProvider<RepairReadyEmailTransport> provider = provider();
            assertThat(new RepairReadyEmailWorker(store, provider, true, true, true, quarantine).runNext()).isFalse();
            verifyNoInteractions(store, provider);
        }
    }
    @Test void callerTransactionNeverResolvesTransportOrClaims() {
        var store = mock(RepairReadyEmailStore.class);
        ObjectProvider<RepairReadyEmailTransport> provider = provider();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            assertThat(new RepairReadyEmailWorker(store, provider, true, true, true, "false").runNext()).isFalse();
            verifyNoInteractions(store, provider);
        } finally { TransactionSynchronizationManager.setActualTransactionActive(false); }
    }
    @Test void missingPortNeverClaims() {
        var store = mock(RepairReadyEmailStore.class);
        ObjectProvider<RepairReadyEmailTransport> provider = provider();
        assertThat(new RepairReadyEmailWorker(store, provider, true, true, true, "false").runNext()).isFalse();
        verifyNoInteractions(store);
    }
    @Test void providerIntroducedTransactionIsRejectedBeforeClaim() {
        var store = mock(RepairReadyEmailStore.class);
        ObjectProvider<RepairReadyEmailTransport> provider = provider();
        when(provider.getIfAvailable()).thenAnswer(call -> {
            TransactionSynchronizationManager.setActualTransactionActive(true);
            return mock(RepairReadyEmailTransport.class);
        });
        try {
            assertThat(new RepairReadyEmailWorker(store, provider, true, true, true, "false").runNext()).isFalse();
            verifyNoInteractions(store);
        } finally { TransactionSynchronizationManager.setActualTransactionActive(false); }
    }
    @Test void unknownClaimCommitCannotSendOrCompensate() {
        var store = mock(RepairReadyEmailStore.class);
        ObjectProvider<RepairReadyEmailTransport> provider = provider();
        var transport = mock(RepairReadyEmailTransport.class);
        when(provider.getIfAvailable()).thenReturn(transport);
        when(store.claimNext()).thenThrow(new IllegalStateException("Synthetic unknown commit"));
        assertThat(new RepairReadyEmailWorker(store, provider, true, true, true, "false").runNext()).isFalse();
        verifyNoInteractions(transport);
        verify(store, never()).acknowledge(any(), any());
    }
    @Test void unknownAckAfterAcceptanceIsNotCompensated() {
        var store = mock(RepairReadyEmailStore.class);
        ObjectProvider<RepairReadyEmailTransport> provider = provider();
        var transport = mock(RepairReadyEmailTransport.class);
        var claim = new RepairReadyEmailStore.Claim(java.util.UUID.randomUUID(), 1, 2, java.util.UUID.randomUUID(), 1);
        when(provider.getIfAvailable()).thenReturn(transport);
        when(store.claimNext()).thenReturn(claim, null);
        when(store.target(claim)).thenReturn(new RepairReadyEmailTransport.Request("recipient@synthetic.invalid", "CODE123"));
        when(transport.send(any(), any())).thenReturn(RepairReadyEmailTransport.Result.ACCEPTED);
        doThrow(new IllegalStateException("Synthetic unknown ACK")).when(store).acknowledge(claim, RepairReadyEmailStore.Outcome.ACCEPTED);
        var worker = new RepairReadyEmailWorker(store, provider, true, true, true, "false");
        assertThat(worker.runNext()).isTrue();
        assertThat(worker.runNext()).isFalse();
        verify(transport, times(1)).send(any(), any());
        verify(store, times(1)).acknowledge(any(), any());
    }
    @Test void targetLookupFailureIsKnownBeforeSend() {
        var store = mock(RepairReadyEmailStore.class);
        ObjectProvider<RepairReadyEmailTransport> provider = provider();
        var transport = mock(RepairReadyEmailTransport.class);
        var claim = new RepairReadyEmailStore.Claim(java.util.UUID.randomUUID(), 1, 2, java.util.UUID.randomUUID(), 1);
        when(provider.getIfAvailable()).thenReturn(transport);
        when(store.claimNext()).thenReturn(claim);
        when(store.target(claim)).thenThrow(new IllegalStateException("Synthetic current target unavailable"));
        assertThat(new RepairReadyEmailWorker(store, provider, true, true, true, "false").runNext()).isTrue();
        verifyNoInteractions(transport);
        verify(store).acknowledge(claim, RepairReadyEmailStore.Outcome.PRE_SEND_FAILURE);
    }
    @SuppressWarnings("unchecked") private ObjectProvider<RepairReadyEmailTransport> provider() { return mock(ObjectProvider.class); }
}
