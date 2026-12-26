package com.leonardorozza.mvgrreparacionesbackend.observability;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ReportBudgetTest {

    private static final long HOUR = 3_600_000;
    private final ReportBudget budget = new ReportBudget();

    private int allowed(String failure, int attempts, long now) {
        int count = 0;
        for (int attempt = 0; attempt < attempts; attempt++) if (budget.allows(failure, now)) count++;
        return count;
    }

    @Test
    void aRepeatedFailureLeavesRoomForAnother() {
        assertThat(allowed("base caída", 1_000, 0)).isEqualTo(ReportBudget.PER_FAILURE);
        assertThat(allowed("otra", 1, 0)).isOne();
    }

    @Test
    void manyDifferentFailuresAlsoHaveALimit() {
        int total = 0;
        for (int failure = 0; failure < 1_000; failure++) total += allowed("falla " + failure, 1, 0);
        assertThat(total).isEqualTo(ReportBudget.PER_HOUR);
    }

    @Test
    void theNextHourStartsAgain() {
        allowed("base caída", 100, 0);
        assertThat(allowed("base caída", 100, HOUR - 1)).isZero();
        assertThat(allowed("base caída", 100, HOUR)).isEqualTo(ReportBudget.PER_FAILURE);
    }
}
