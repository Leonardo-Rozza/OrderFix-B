-- Verified paid terms and confirmed renewal cancellation; historical rows remain unverified.
ALTER TABLE public.suscripciones
    ADD COLUMN pro_paid_through TIMESTAMP WITH TIME ZONE,
    ADD COLUMN pro_paid_provider_link_id BIGINT;
ALTER TABLE public.subscription_payments
    ADD COLUMN provider_link_id BIGINT,
    ADD COLUMN approved_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE public.subscription_provider_links
    ADD COLUMN cancellation_confirmed_at TIMESTAMP WITH TIME ZONE,
    ADD CONSTRAINT uq_subscription_provider_link_subscription_v43 UNIQUE (id, suscripcion_id),
    ADD CONSTRAINT uq_subscription_provider_link_binding_v43 UNIQUE (id, suscripcion_id, provider),
    ADD CONSTRAINT ck_subscription_provider_cancellation_v43 CHECK (
        cancellation_confirmed_at IS NULL OR isfinite(cancellation_confirmed_at));

ALTER TABLE public.suscripciones
    ADD CONSTRAINT ck_suscripcion_paid_metadata_v43 CHECK (
        (pro_paid_through IS NULL AND pro_paid_provider_link_id IS NULL)
        OR (pro_paid_through IS NOT NULL AND pro_paid_provider_link_id IS NOT NULL
            AND isfinite(pro_paid_through))),
    ADD CONSTRAINT fk_suscripcion_paid_provider_link_v43
        FOREIGN KEY (pro_paid_provider_link_id, id)
        REFERENCES public.subscription_provider_links (id, suscripcion_id) ON DELETE RESTRICT;

ALTER TABLE public.subscription_payments
    ADD CONSTRAINT ck_subscription_payment_approved_metadata_v43 CHECK (
        (approved_at IS NULL AND provider_link_id IS NULL)
        OR (approved_at IS NOT NULL AND provider_link_id IS NOT NULL AND isfinite(approved_at)
            AND external_payment_id IS NOT NULL AND btrim(external_payment_id) <> '')),
    ADD CONSTRAINT fk_subscription_payment_provider_binding_v43
        FOREIGN KEY (provider_link_id, suscripcion_id, provider)
        REFERENCES public.subscription_provider_links (id, suscripcion_id, provider) ON DELETE RESTRICT;
CREATE UNIQUE INDEX uq_subscription_payment_actual_evidence_v43
    ON public.subscription_payments (provider, external_payment_id) WHERE approved_at IS NOT NULL;

CREATE FUNCTION public.suscripcion_paid_metadata_guard_v43() RETURNS trigger
LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
    IF TG_TABLE_SCHEMA <> 'public' OR TG_TABLE_NAME <> 'suscripciones'
        OR TG_OP NOT IN ('INSERT','UPDATE') THEN
        RAISE EXCEPTION 'invalid paid subscription operation' USING ERRCODE='23514';
    END IF;
    IF TG_OP='UPDATE' AND (NEW.id,NEW.taller_id) IS DISTINCT FROM (OLD.id,OLD.taller_id) THEN
        RAISE EXCEPTION 'subscription identity is immutable' USING ERRCODE='23514';
    END IF;
    IF (TG_OP='INSERT' AND (NEW.pro_paid_through IS NOT NULL OR NEW.pro_paid_provider_link_id IS NOT NULL))
        OR (TG_OP='UPDATE' AND (NEW.pro_paid_through,NEW.pro_paid_provider_link_id)
            IS DISTINCT FROM (OLD.pro_paid_through,OLD.pro_paid_provider_link_id)) THEN
        IF public.cuenta_cierre_estado_v33(NEW.taller_id) <> 'ABIERTO' THEN
            RAISE EXCEPTION 'paid metadata is fenced by workshop closure' USING ERRCODE='P0033';
        END IF;
        IF NEW.pro_paid_provider_link_id IS NOT NULL AND NOT EXISTS (
            SELECT 1 FROM public.subscription_provider_links link
             WHERE link.id=NEW.pro_paid_provider_link_id AND link.suscripcion_id=NEW.id
               AND link.is_current
               AND NOT EXISTS (SELECT 1 FROM public.cuenta_cierre_efectos effect
                    WHERE effect.link_id=link.id AND effect.tipo='CANCELAR_RENOVACION')
               AND NOT EXISTS (SELECT 1 FROM public.cuenta_cierre_efectos effect
                    WHERE effect.taller_id=NEW.taller_id AND effect.tipo='REVISAR_RENOVACION'
                      AND effect.estado='INCIERTO')) THEN
            RAISE EXCEPTION 'paid provider link is unavailable' USING ERRCODE='23514';
        END IF;
    END IF;
    RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION public.suscripcion_paid_metadata_guard_v43() FROM PUBLIC;
CREATE TRIGGER zz_suscripcion_paid_v43 BEFORE INSERT OR UPDATE ON public.suscripciones
    FOR EACH ROW EXECUTE FUNCTION public.suscripcion_paid_metadata_guard_v43();

CREATE FUNCTION public.subscription_payment_paid_anchor_guard_v43() RETURNS trigger
LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE workshop BIGINT;
BEGIN
    IF TG_TABLE_SCHEMA <> 'public' OR TG_TABLE_NAME <> 'subscription_payments'
        OR TG_OP NOT IN ('INSERT','UPDATE') THEN
        RAISE EXCEPTION 'invalid approved payment operation' USING ERRCODE='23514';
    END IF;
    IF TG_OP='UPDATE' THEN
        IF (NEW.id,NEW.suscripcion_id,NEW.provider,NEW.external_authorized_payment_id)
            IS DISTINCT FROM (OLD.id,OLD.suscripcion_id,OLD.provider,OLD.external_authorized_payment_id)
            OR (OLD.external_payment_id IS NOT NULL AND NEW.external_payment_id IS DISTINCT FROM OLD.external_payment_id)
            OR (OLD.approved_at IS NOT NULL AND (NEW.provider_link_id,NEW.approved_at)
                IS DISTINCT FROM (OLD.provider_link_id,OLD.approved_at)) THEN
            RAISE EXCEPTION 'approved payment identity is immutable' USING ERRCODE='23514';
        END IF;
    END IF;
    IF (TG_OP='INSERT' AND (NEW.provider_link_id IS NOT NULL OR NEW.approved_at IS NOT NULL))
        OR (TG_OP='UPDATE' AND (NEW.provider_link_id,NEW.approved_at)
            IS DISTINCT FROM (OLD.provider_link_id,OLD.approved_at)) THEN
        SELECT subscription.taller_id INTO workshop FROM public.suscripciones subscription WHERE subscription.id=NEW.suscripcion_id;
        IF workshop IS NULL OR public.cuenta_cierre_estado_v33(workshop) <> 'ABIERTO' THEN
            RAISE EXCEPTION 'approved payment metadata is fenced by workshop closure' USING ERRCODE='P0033';
        END IF;
        IF NEW.provider_link_id IS NOT NULL AND NOT EXISTS (
            SELECT 1 FROM public.subscription_provider_links link
             WHERE link.id=NEW.provider_link_id AND link.suscripcion_id=NEW.suscripcion_id
               AND link.provider=NEW.provider AND link.is_current) THEN
            RAISE EXCEPTION 'approved payment provider binding is unavailable' USING ERRCODE='23514';
        END IF;
    END IF;
    RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION public.subscription_payment_paid_anchor_guard_v43() FROM PUBLIC;
CREATE TRIGGER zz_subscription_payment_paid_anchor_v43 BEFORE INSERT OR UPDATE ON public.subscription_payments
    FOR EACH ROW EXECUTE FUNCTION public.subscription_payment_paid_anchor_guard_v43();

CREATE FUNCTION public.subscription_provider_terminal_guard_v43() RETURNS trigger
LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE workshop BIGINT;
BEGIN
    IF TG_TABLE_SCHEMA <> 'public' OR TG_TABLE_NAME <> 'subscription_provider_links'
        OR TG_OP NOT IN ('INSERT','UPDATE') THEN
        RAISE EXCEPTION 'invalid subscription provider operation' USING ERRCODE='23514';
    END IF;
    IF TG_OP='UPDATE' AND (
        (NEW.id,NEW.suscripcion_id,NEW.provider,NEW.external_reference,NEW.idempotency_key)
            IS DISTINCT FROM (OLD.id,OLD.suscripcion_id,OLD.provider,OLD.external_reference,OLD.idempotency_key)
        OR (OLD.external_subscription_id IS NOT NULL AND NEW.external_subscription_id IS DISTINCT FROM OLD.external_subscription_id)
        OR (OLD.cancellation_confirmed_at IS NOT NULL AND NEW.cancellation_confirmed_at IS DISTINCT FROM OLD.cancellation_confirmed_at)) THEN
        RAISE EXCEPTION 'subscription provider identity is immutable' USING ERRCODE='23514';
    END IF;
    IF NEW.external_subscription_id IS NOT NULL AND btrim(NEW.external_subscription_id)=''
        AND (TG_OP='INSERT' OR NEW.external_subscription_id IS DISTINCT FROM OLD.external_subscription_id) THEN
        RAISE EXCEPTION 'subscription provider identity is unavailable' USING ERRCODE='23514';
    END IF;
    IF (TG_OP='INSERT' AND NEW.cancellation_confirmed_at IS NOT NULL)
        OR (TG_OP='UPDATE' AND NEW.cancellation_confirmed_at IS DISTINCT FROM OLD.cancellation_confirmed_at) THEN
        SELECT subscription.taller_id INTO workshop FROM public.suscripciones subscription WHERE subscription.id=NEW.suscripcion_id;
        IF workshop IS NULL OR public.cuenta_cierre_estado_v33(workshop) <> 'ABIERTO' THEN
            RAISE EXCEPTION 'cancellation metadata is fenced by workshop closure' USING ERRCODE='P0033';
        END IF;
        IF NOT NEW.is_current OR NEW.external_subscription_id IS NULL OR btrim(NEW.external_subscription_id)='' THEN
            RAISE EXCEPTION 'cancellation provider identity is unavailable' USING ERRCODE='23514';
        END IF;
    END IF;
    RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION public.subscription_provider_terminal_guard_v43() FROM PUBLIC;
CREATE TRIGGER zz_subscription_provider_terminal_v43 BEFORE INSERT OR UPDATE ON public.subscription_provider_links
    FOR EACH ROW EXECUTE FUNCTION public.subscription_provider_terminal_guard_v43();
