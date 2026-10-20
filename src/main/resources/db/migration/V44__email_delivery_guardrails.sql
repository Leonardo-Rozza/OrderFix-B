-- Shared delivery admission survives process restarts and coordinates all application replicas.
CREATE TABLE public.email_send_daily_budget (
    utc_day date NOT NULL,
    attempt_count integer NOT NULL,
    CONSTRAINT pk_email_send_daily_budget PRIMARY KEY (utc_day),
    CONSTRAINT ck_email_send_daily_budget_attempt_count CHECK (attempt_count >= 0)
);

-- Only a normalized-recipient digest is retained, never an email address or message content.
CREATE TABLE public.email_send_recipient_cooldown (
    recipient_digest varchar(64) NOT NULL,
    last_attempt_at timestamptz NOT NULL,
    CONSTRAINT pk_email_send_recipient_cooldown PRIMARY KEY (recipient_digest),
    CONSTRAINT ck_email_send_recipient_digest CHECK (recipient_digest ~ '^[0-9a-f]{64}$')
);
