-- Mercado Pago retries a rejected charge on the same invoice, possibly as a new payment. Only a rejected, never
-- approved invoice may change its payment; every other rule of the V43 guard stays the same.
CREATE OR REPLACE FUNCTION public.subscription_payment_paid_anchor_guard_v43() RETURNS trigger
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
            OR (OLD.external_payment_id IS NOT NULL AND NEW.external_payment_id IS DISTINCT FROM OLD.external_payment_id
                AND NOT (OLD.approved_at IS NULL AND OLD.payment_status IS NOT DISTINCT FROM 'rejected'
                    AND NEW.external_payment_id IS NOT NULL))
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
