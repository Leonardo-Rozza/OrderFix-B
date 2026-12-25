-- Each subscription keeps the price it was contracted at. 24900 ARS is the only price ever offered before this
-- migration; a constant default fills existing rows without firing the closure guards. Then it is dropped so a new
-- link without a price is visible. Columns stay nullable: the previous version may insert links while it is replaced.
SET LOCAL lock_timeout = '5s';

ALTER TABLE public.subscription_provider_links
    ADD COLUMN amount NUMERIC(12, 2) DEFAULT 24900.00,
    ADD COLUMN currency VARCHAR(3) DEFAULT 'ARS',
    ADD COLUMN regular_amount NUMERIC(12, 2),
    ADD COLUMN promo_months INTEGER,
    ADD COLUMN regular_price_since TIMESTAMP WITH TIME ZONE;
ALTER TABLE public.subscription_provider_links
    ALTER COLUMN amount DROP DEFAULT,
    ALTER COLUMN currency DROP DEFAULT,
    ADD CONSTRAINT ck_subscription_provider_price_v70 CHECK (
        (amount IS NULL AND currency IS NULL AND regular_amount IS NULL)
        OR (amount IS NOT NULL AND currency IS NOT NULL AND amount > 0 AND currency ~ '^[A-Z]{3}$')),
    -- A founder price: cheaper for some months, then the regular amount.
    ADD CONSTRAINT ck_subscription_provider_promo_v70 CHECK (
        (regular_amount IS NULL AND promo_months IS NULL AND regular_price_since IS NULL)
        OR (regular_amount IS NOT NULL AND amount IS NOT NULL AND promo_months IS NOT NULL
            AND regular_amount > amount AND promo_months BETWEEN 1 AND 24));

CREATE INDEX idx_subscription_provider_promo_v70
    ON public.subscription_provider_links (suscripcion_id) WHERE promo_months IS NOT NULL;

CREATE FUNCTION public.subscription_provider_price_guard_v70() RETURNS trigger
LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
    IF (OLD.amount IS NOT NULL AND (NEW.amount,NEW.currency,NEW.regular_amount,NEW.promo_months)
            IS DISTINCT FROM (OLD.amount,OLD.currency,OLD.regular_amount,OLD.promo_months))
        OR (OLD.regular_price_since IS NOT NULL
            AND NEW.regular_price_since IS DISTINCT FROM OLD.regular_price_since) THEN
        RAISE EXCEPTION 'contracted price is immutable' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION public.subscription_provider_price_guard_v70() FROM PUBLIC;
CREATE TRIGGER zz_subscription_provider_price_v70 BEFORE UPDATE ON public.subscription_provider_links
    FOR EACH ROW EXECUTE FUNCTION public.subscription_provider_price_guard_v70();

ALTER TABLE public.suscripcion_email_eventos
    DROP CONSTRAINT ck_suscripcion_email_tipo,
    ADD CONSTRAINT ck_suscripcion_email_tipo CHECK (tipo IN (
        'PRO_ACTIVADO', 'PAGO_RECIBIDO', 'PRO_RECUPERADO', 'COBRO_RECHAZADO',
        'RENOVACION_CANCELADA', 'PRO_POR_TERMINAR', 'PRO_TERMINADO', 'PRUEBA_POR_TERMINAR',
        'PRECIO_POR_CAMBIAR'));
