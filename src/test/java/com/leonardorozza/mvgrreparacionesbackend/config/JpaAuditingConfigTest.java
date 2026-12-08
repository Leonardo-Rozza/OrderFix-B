package com.leonardorozza.mvgrreparacionesbackend.config;

import org.junit.jupiter.api.RepeatedTest;

import java.time.LocalDateTime;
import java.time.temporal.TemporalAccessor;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Audited timestamps are returned to clients before they are reloaded, so they must already carry the
 * microsecond precision PostgreSQL stores; Linux JVM clocks otherwise produce nanoseconds.
 */
class JpaAuditingConfigTest {

    @RepeatedTest(20)
    void auditingTimestampsUseTheStoredMicrosecondPrecision() {
        TemporalAccessor now = new JpaAuditingConfig().auditingDateTimeProvider().getNow().orElseThrow();

        assertThat(now).isInstanceOf(LocalDateTime.class);
        assertThat(((LocalDateTime) now).getNano() % 1_000).isZero();
    }
}
