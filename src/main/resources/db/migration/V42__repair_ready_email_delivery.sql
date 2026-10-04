-- Delivery metadata only; preserve existing capture events and never persist recipients or bearer links.
ALTER TABLE public.reparacion_email_eventos
    ADD COLUMN attempt_count INTEGER,
    ADD COLUMN available_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN lease_token UUID,
    ADD COLUMN lease_until TIMESTAMP WITH TIME ZONE,
    ADD COLUMN accepted_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;

-- Index before backfill so indexed metadata changes cannot create HOT-chain catalog drift.
CREATE INDEX idx_reparacion_email_pending
    ON public.reparacion_email_eventos (available_at, created_at, id)
    WHERE estado IN ('PENDIENTE', 'FALLO_PREVIO') AND attempt_count < 10;
CREATE INDEX idx_reparacion_email_lease_expiry
    ON public.reparacion_email_eventos (lease_until, id) WHERE estado = 'EN_CURSO';

-- Fill from the original event time before setting defaults: avoid time-dependent fast-default catalogs.
UPDATE public.reparacion_email_eventos
   SET attempt_count = 0, available_at = created_at, updated_at = created_at;

ALTER TABLE public.reparacion_email_eventos
    ALTER COLUMN attempt_count SET DEFAULT 0,
    ALTER COLUMN attempt_count SET NOT NULL,
    ALTER COLUMN available_at SET DEFAULT CURRENT_TIMESTAMP,
    ALTER COLUMN available_at SET NOT NULL,
    ALTER COLUMN updated_at SET DEFAULT CURRENT_TIMESTAMP,
    ALTER COLUMN updated_at SET NOT NULL,
    DROP CONSTRAINT reparacion_email_eventos_estado_check,
    ADD CONSTRAINT ck_reparacion_email_estado CHECK (
        estado IN ('PENDIENTE', 'SIN_EMAIL', 'EN_CURSO', 'ACEPTADO', 'FALLO_PREVIO', 'INCIERTO')),
    ADD CONSTRAINT ck_reparacion_email_attempt_count CHECK (attempt_count BETWEEN 0 AND 10),
    ADD CONSTRAINT ck_reparacion_email_attempt_state CHECK (
        estado IN ('PENDIENTE', 'SIN_EMAIL') OR attempt_count > 0),
    ADD CONSTRAINT ck_reparacion_email_lease CHECK (
        (estado = 'EN_CURSO' AND lease_token IS NOT NULL AND lease_until IS NOT NULL AND lease_until > updated_at)
        OR (estado <> 'EN_CURSO' AND lease_token IS NULL AND lease_until IS NULL)),
    ADD CONSTRAINT ck_reparacion_email_acceptance CHECK (
        (estado = 'ACEPTADO' AND accepted_at IS NOT NULL)
        OR (estado <> 'ACEPTADO' AND accepted_at IS NULL));
