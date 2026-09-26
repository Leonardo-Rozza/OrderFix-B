-- Preserve historical charges while identifying new retryable manual operations.
ALTER TABLE public.cobros
    ADD COLUMN operacion_id UUID,
    ADD CONSTRAINT uq_cobros_taller_reparacion_operacion
        UNIQUE (taller_id, reparacion_id, operacion_id);
