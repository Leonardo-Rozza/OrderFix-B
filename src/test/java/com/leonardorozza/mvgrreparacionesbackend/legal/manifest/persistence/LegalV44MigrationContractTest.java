package com.leonardorozza.mvgrreparacionesbackend.legal.manifest.persistence;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/** The shared email budget is additive, durable and independent of a workshop or process. */
class LegalV44MigrationContractTest {
    @Test
    void migrationDefinesBothDurableAdmissionTablesWithoutMutatingHistoricalData() throws Exception {
        try (InputStream resource = getClass().getResourceAsStream(
                "/db/migration/V44__email_delivery_guardrails.sql")) {
            assertThat(resource).as("V44 shared email admission migration").isNotNull();
            String sql = new String(resource.readAllBytes(), StandardCharsets.UTF_8)
                    .replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);

            assertThat(sql).contains("create table public.email_send_daily_budget (",
                    "utc_day date not null", "attempt_count integer not null",
                    "primary key (utc_day)", "check (attempt_count >= 0)",
                    "create table public.email_send_recipient_cooldown (",
                    "recipient_digest varchar(64) not null", "last_attempt_at timestamptz not null",
                    "primary key (recipient_digest)", "check (recipient_digest ~ '^[0-9a-f]{64}$')");
            assertThat(sql).doesNotContain("drop table", "truncate ", "delete from", "update ",
                    "alter table", "create function", "create trigger", "references ");
        }
    }
}
