package com.leonardorozza.mvgrreparacionesbackend.service.email;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Shared durable admission, followed by an in-process, recipient-bound single-use SMTP permit. */
@Service
public class EmailDeliveryGuard {
    public enum Channel { ACCOUNT, REPAIR, CLOSURE, SUBSCRIPTION }
    public enum Reason { ADMITTED, DISABLED, DAILY_LIMIT, COOLDOWN, UNAVAILABLE }
    public record Admission(Reason reason, Permit permit) {
        public boolean admitted() { return reason == Reason.ADMITTED && permit != null; }
        @Override public String toString() { return "EmailAdmission[" + reason + "]"; }
    }
    public static final class Permit {
        private final EmailDeliveryGuard owner;
        private final String digest;
        private final AtomicBoolean consumed = new AtomicBoolean();
        private Permit(EmailDeliveryGuard owner, String digest) { this.owner = owner; this.digest = digest; }
        @Override public String toString() { return "EmailSendPermit[redacted]"; }
    }

    private static final Logger LOG = LoggerFactory.getLogger(EmailDeliveryGuard.class);
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final MeterRegistry metrics;
    private final boolean mailEnabled;
    private final int dailyLimit;
    private final int cooldownSeconds;
    private final Clock testClock;

    @Autowired
    public EmailDeliveryGuard(JdbcTemplate jdbc, PlatformTransactionManager manager, MeterRegistry metrics,
            @Value("${mail.enabled:false}") boolean mailEnabled,
            @Value("${ordenfix.email.daily-attempt-limit:80}") int dailyLimit,
            @Value("${ordenfix.email.recipient-cooldown-seconds:60}") int cooldownSeconds) {
        this(jdbc, manager, metrics, mailEnabled, dailyLimit, cooldownSeconds, null);
    }

    EmailDeliveryGuard(JdbcTemplate jdbc, PlatformTransactionManager manager, MeterRegistry metrics,
            boolean mailEnabled, int dailyLimit, int cooldownSeconds, Clock testClock) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.metrics = Objects.requireNonNull(metrics);
        if (dailyLimit <= 0 || cooldownSeconds <= 0) {
            throw new IllegalArgumentException("Email admission limits must be positive integers.");
        }
        this.mailEnabled = mailEnabled;
        this.dailyLimit = dailyLimit;
        this.cooldownSeconds = cooldownSeconds;
        this.testClock = testClock;
        transaction = new TransactionTemplate(Objects.requireNonNull(manager));
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.setTimeout(5);
    }

    /** Call before starting token/business transactions. An uncertain commit never returns a permit. */
    public Admission reserve(String recipient, Channel channel) {
        Admission result;
        if (!mailEnabled) result = denied(Reason.DISABLED);
        else if (TransactionSynchronizationManager.isActualTransactionActive()) result = denied(Reason.UNAVAILABLE);
        else {
            try {
                String digest = recipientDigest(recipient);
                result = transaction.execute(status -> {
                    jdbc.execute("SET LOCAL lock_timeout = '2s'");
                    jdbc.execute("SET LOCAL statement_timeout = '4s'");
                    var day = now().atOffset(ZoneOffset.UTC).toLocalDate();
                    jdbc.update("INSERT INTO public.email_send_daily_budget(utc_day,attempt_count) VALUES (?,0) ON CONFLICT (utc_day) DO NOTHING", day);
                    Integer used = jdbc.queryForObject("SELECT attempt_count FROM public.email_send_daily_budget WHERE utc_day=? FOR UPDATE", Integer.class, day);
                    if (used == null || used >= dailyLimit) return denied(Reason.DAILY_LIMIT);
                    jdbc.update("INSERT INTO public.email_send_recipient_cooldown(recipient_digest,last_attempt_at) VALUES (?,TIMESTAMPTZ '1970-01-01 00:00:00+00') ON CONFLICT (recipient_digest) DO NOTHING", digest);
                    Timestamp previous = jdbc.queryForObject("SELECT last_attempt_at FROM public.email_send_recipient_cooldown WHERE recipient_digest=? FOR UPDATE", Timestamp.class, digest);
                    Instant current = now();
                    // A lock wait across midnight must not charge a previous UTC day.
                    if (!day.equals(current.atOffset(ZoneOffset.UTC).toLocalDate())) {
                        status.setRollbackOnly();
                        return denied(Reason.UNAVAILABLE);
                    }
                    if (previous == null) throw new IllegalStateException("Missing recipient admission row");
                    if (previous.toInstant().plusSeconds(cooldownSeconds).isAfter(current)) return denied(Reason.COOLDOWN);
                    if (jdbc.update("UPDATE public.email_send_daily_budget SET attempt_count=attempt_count+1 WHERE utc_day=? AND attempt_count<?", day, dailyLimit) != 1)
                        throw new IllegalStateException("Email admission budget changed unexpectedly");
                    if (jdbc.update("UPDATE public.email_send_recipient_cooldown SET last_attempt_at=? WHERE recipient_digest=?", Timestamp.from(current), digest) != 1)
                        throw new IllegalStateException("Email admission recipient changed unexpectedly");
                    return new Admission(Reason.ADMITTED, new Permit(this, digest));
                });
                if (result == null) result = denied(Reason.UNAVAILABLE);
            } catch (RuntimeException invalidOrUncertain) {
                // No raw SQL, address, token, exception message or provider content leaves this boundary.
                LOG.warn("Email admission failed: channel={}. Cause: {}", channel, FailureCause.of(invalidOrUncertain));
                result = denied(Reason.UNAVAILABLE);
            }
        }
        try {
            metrics.counter("ordenfix.email.admission", "channel", channel.name().toLowerCase(Locale.ROOT),
                    "reason", result.reason().name().toLowerCase(Locale.ROOT)).increment();
        } catch (RuntimeException unavailableMetrics) { LOG.warn("Email admission metrics unavailable."); }
        return result;
    }

    /** Consume immediately before SMTP, never inside a business transaction or more than once. */
    public boolean consume(Permit permit, String recipient) {
        if (!mailEnabled || permit == null || permit.owner != this
                || TransactionSynchronizationManager.isActualTransactionActive()) return false;
        try {
            return permit.digest.equals(recipientDigest(recipient)) && permit.consumed.compareAndSet(false, true);
        } catch (RuntimeException invalidRecipient) { return false; }
    }

    public void record(Channel channel, EmailDeliveryOutcome outcome) {
        try {
            metrics.counter("ordenfix.email.delivery", "channel", channel.name().toLowerCase(Locale.ROOT),
                    "outcome", outcome.name().toLowerCase(Locale.ROOT)).increment();
        } catch (RuntimeException unavailableMetrics) { LOG.warn("Email delivery metrics unavailable."); }
        if (outcome == EmailDeliveryOutcome.UNCERTAIN || outcome == EmailDeliveryOutcome.UNAVAILABLE) {
            LOG.warn("Email delivery outcome: channel={}, outcome={}.", channel, outcome);
        }
    }

    private static Admission denied(Reason reason) { return new Admission(reason, null); }
    private Instant now() {
        if (testClock != null) return testClock.instant();
        Timestamp timestamp = jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class);
        return Objects.requireNonNull(timestamp, "database clock").toInstant();
    }
    static String recipientDigest(String recipient) {
        if (recipient == null || recipient.isBlank() || recipient.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid email admission recipient");
        }
        String normalized = recipient.strip().toLowerCase(Locale.ROOT);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException("SHA-256 unavailable"); }
    }
}
