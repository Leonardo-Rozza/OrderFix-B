-- Public requests to stop paying, to close the account or to withdraw from a contract, asked for without signing in.
-- There is no reference to a user or a workshop on purpose: the email is only what somebody wrote, not a proof of who asks,
-- and the record has to outlive the account it may ask to close.
CREATE TABLE public.solicitudes_consumidor (
    id UUID PRIMARY KEY,
    codigo VARCHAR(20) NOT NULL,
    tipo VARCHAR(16) NOT NULL,
    email VARCHAR(254) NOT NULL,
    motivo VARCHAR(1000),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    -- Filled by hand when somebody resolves it: see docs/runbooks/solicitudes-datos-y-cierre.md.
    atendida_at TIMESTAMP WITH TIME ZONE,
    resolucion VARCHAR(500),
    CONSTRAINT uq_solicitud_consumidor_codigo UNIQUE (codigo),
    CONSTRAINT ck_solicitud_consumidor_tipo CHECK (tipo IN ('BAJA_PLAN', 'BAJA_CUENTA', 'ARREPENTIMIENTO')),
    CONSTRAINT ck_solicitud_consumidor_atendida CHECK (
        (atendida_at IS NULL AND resolucion IS NULL) OR (atendida_at IS NOT NULL AND length(btrim(resolucion)) > 0))
);

CREATE INDEX idx_solicitud_consumidor_email ON public.solicitudes_consumidor (email, created_at);

-- One row per email to send. It is repeated until the provider accepts it: a duplicate is better than a lost request.
CREATE TABLE public.solicitud_consumidor_emails (
    solicitud_id UUID NOT NULL,
    destino VARCHAR(12) NOT NULL,
    intentos INTEGER NOT NULL DEFAULT 0,
    proximo_intento_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    aceptado_at TIMESTAMP WITH TIME ZONE,
    PRIMARY KEY (solicitud_id, destino),
    CONSTRAINT fk_solicitud_consumidor_email FOREIGN KEY (solicitud_id)
        REFERENCES public.solicitudes_consumidor (id) ON DELETE CASCADE,
    CONSTRAINT ck_solicitud_consumidor_email_destino CHECK (destino IN ('SOLICITANTE', 'OPERADOR')),
    CONSTRAINT ck_solicitud_consumidor_email_intentos CHECK (intentos BETWEEN 0 AND 12)
);

CREATE INDEX idx_solicitud_consumidor_email_pendiente
    ON public.solicitud_consumidor_emails (proximo_intento_at) WHERE aceptado_at IS NULL;
