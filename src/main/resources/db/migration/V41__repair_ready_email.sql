-- A durable completion event contains no recipient, body or public tracking secret.
ALTER TABLE public.reparaciones
    ADD CONSTRAINT uq_reparaciones_id_taller UNIQUE (id, taller_id);

CREATE TABLE public.reparacion_email_eventos (
    id UUID PRIMARY KEY,
    taller_id BIGINT NOT NULL,
    reparacion_id BIGINT NOT NULL,
    evento VARCHAR(20) NOT NULL CHECK (evento = 'COMPLETADO'),
    estado VARCHAR(16) NOT NULL CHECK (estado IN ('PENDIENTE', 'SIN_EMAIL')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_reparacion_email_evento UNIQUE (taller_id, reparacion_id, evento),
    CONSTRAINT fk_reparacion_email_pertenencia FOREIGN KEY (reparacion_id, taller_id)
        REFERENCES public.reparaciones (id, taller_id) ON DELETE CASCADE
);
