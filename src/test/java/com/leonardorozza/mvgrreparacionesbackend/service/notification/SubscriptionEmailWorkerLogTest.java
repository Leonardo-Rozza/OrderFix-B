package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.observability.LogCapture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessResourceFailureException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SubscriptionEmailWorkerLogTest {

    @Test void anEmailThatCannotBeTakenFromTheQueueSaysWhy() {
        var settings = mock(SubscriptionEmailSettings.class);
        when(settings.active()).thenReturn(true);
        var store = mock(SubscriptionEmailStore.class);
        when(store.claimNext()).thenThrow(new DataAccessResourceFailureException("juan@example.com"));
        @SuppressWarnings("unchecked") ObjectProvider<SubscriptionEmailTransport> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(mock(SubscriptionEmailTransport.class));
        try (var log = new LogCapture(SubscriptionEmailWorker.class)) {
            assertThat(new SubscriptionEmailWorker(store, provider, settings).runNext()).isFalse();
            assertThat(log.only().getFormattedMessage()).contains("DataAccessResourceFailureException").doesNotContain("juan@");
        }
    }
}
