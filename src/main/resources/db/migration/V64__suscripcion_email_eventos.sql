-- Plan emails to the workshop owner. A durable event holds no recipient and no body.
CREATE TABLE public.suscripcion_email_eventos (
    id UUID PRIMARY KEY,
    taller_id BIGINT NOT NULL,
    tipo VARCHAR(24) NOT NULL,
    clave VARCHAR(160) NOT NULL,
    monto NUMERIC(12, 2),
    moneda VARCHAR(3),
    fecha_referencia TIMESTAMP WITH TIME ZONE,
    estado VARCHAR(16) NOT NULL DEFAULT 'PENDIENTE',
    attempt_count INTEGER NOT NULL DEFAULT 0,
    available_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    lease_token UUID,
    lease_until TIMESTAMP WITH TIME ZONE,
    accepted_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_suscripcion_email_evento UNIQUE (taller_id, tipo, clave),
    CONSTRAINT fk_suscripcion_email_taller FOREIGN KEY (taller_id)
        REFERENCES public.talleres (id) ON DELETE CASCADE,
    CONSTRAINT ck_suscripcion_email_tipo CHECK (tipo IN (
        'PRO_ACTIVADO', 'PAGO_RECIBIDO', 'PRO_RECUPERADO', 'COBRO_RECHAZADO',
        'RENOVACION_CANCELADA', 'PRO_POR_TERMINAR', 'PRO_TERMINADO', 'PRUEBA_POR_TERMINAR')),
    CONSTRAINT ck_suscripcion_email_estado CHECK (
        estado IN ('PENDIENTE', 'SIN_EMAIL', 'EN_CURSO', 'ACEPTADO', 'FALLO_PREVIO', 'INCIERTO', 'DESCARTADO')),
    CONSTRAINT ck_suscripcion_email_attempt_count CHECK (attempt_count BETWEEN 0 AND 10),
    CONSTRAINT ck_suscripcion_email_attempt_state CHECK (
        estado IN ('PENDIENTE', 'SIN_EMAIL', 'DESCARTADO') OR attempt_count > 0),
    CONSTRAINT ck_suscripcion_email_lease CHECK (
        (estado = 'EN_CURSO' AND lease_token IS NOT NULL AND lease_until IS NOT NULL AND lease_until > updated_at)
        OR (estado <> 'EN_CURSO' AND lease_token IS NULL AND lease_until IS NULL)),
    CONSTRAINT ck_suscripcion_email_acceptance CHECK (
        (estado = 'ACEPTADO' AND accepted_at IS NOT NULL)
        OR (estado <> 'ACEPTADO' AND accepted_at IS NULL))
);

CREATE INDEX idx_suscripcion_email_pending
    ON public.suscripcion_email_eventos (available_at, created_at, id)
    WHERE estado IN ('PENDIENTE', 'FALLO_PREVIO') AND attempt_count < 10;
CREATE INDEX idx_suscripcion_email_lease_expiry
    ON public.suscripcion_email_eventos (lease_until, id) WHERE estado = 'EN_CURSO';
