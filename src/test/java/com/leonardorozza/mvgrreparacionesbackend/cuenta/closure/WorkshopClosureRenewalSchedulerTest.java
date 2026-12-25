package com.leonardorozza.mvgrreparacionesbackend.cuenta.closure;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class WorkshopClosureRenewalSchedulerTest {
    private final WorkshopClosureEffectWorker worker = mock(WorkshopClosureEffectWorker.class);
    private final WorkshopClosureRenewalScheduler scheduler = new WorkshopClosureRenewalScheduler(worker);

    @Test void aPassHandlesAFewRenewalsAndNeverNotices() {
        when(worker.runNextRenewal()).thenReturn(true);
        scheduler.tick();
        verify(worker, times(5)).runNextRenewal();
        verifyNoMoreInteractions(worker);
    }

    @Test void anEmptyQueueStopsAtOnceAndAFailureDoesNotStopTheNextPass() {
        when(worker.runNextRenewal()).thenThrow(new IllegalStateException("database")).thenReturn(false);
        assertThatCode(scheduler::tick).doesNotThrowAnyException();
        scheduler.tick();
        verify(worker, times(2)).runNextRenewal();
    }
}
