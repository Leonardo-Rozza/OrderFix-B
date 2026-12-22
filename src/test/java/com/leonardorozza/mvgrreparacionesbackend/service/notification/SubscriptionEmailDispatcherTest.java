package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SubscriptionEmailDispatcherTest {
    private final SubscriptionEmailWorker worker = mock(SubscriptionEmailWorker.class);
    private final SubscriptionEmailStore store = mock(SubscriptionEmailStore.class);

    private final SubscriptionNoticeScan scan = mock(SubscriptionNoticeScan.class);

    private SubscriptionEmailDispatcher dispatcher(boolean enabled) {
        return new SubscriptionEmailDispatcher(worker, store, new SubscriptionEmailSettings(enabled, true, "false"),
                scan);
    }

    @Test
    void offMeansNoThreadAndNoPlan() {
        try (var dispatcher = dispatcher(false)) {
            dispatcher.queued(new SubscriptionEmailCapture.Queued());
            assertThat(dispatcher.hasPlannedPass()).isFalse();
            verifyNoInteractions(worker, store, scan);
        }
    }

    @Test
    void onPlansTheStartupPassAndDrainsOnEachPass() {
        when(worker.runNext()).thenReturn(true, true, false);
        try (var dispatcher = dispatcher(true)) {
            assertThat(dispatcher.hasPlannedPass()).isTrue();
            dispatcher.pass();
            verify(worker, times(3)).runNext();
            dispatcher.pass();
            verify(scan, times(1)).scan();
        }
    }

    @Test
    void theNextPassFollowsTheDataAndNothingPendingPlansNothing() {
        try (var dispatcher = dispatcher(true)) {
            when(store.nextDue()).thenReturn(Optional.empty());
            assertThat(dispatcher.nextPassIn()).isEmpty();
            when(store.nextDue()).thenReturn(Optional.of(Duration.ofMinutes(8)));
            assertThat(dispatcher.nextPassIn()).contains(Duration.ofMinutes(8));
            when(store.nextDue()).thenReturn(Optional.of(Duration.ZERO));
            assertThat(dispatcher.nextPassIn()).contains(Duration.ofSeconds(30));
        }
    }
}
