-- Courtesy PRO: a workshop can be granted PRO access until a date without a MercadoPago payment.
-- Granted and revoked by SQL only (see DEPLOY.md). cortesia_pro_hasta is the last day included, Argentine date.
-- The reason is internal and never leaves the backend.
ALTER TABLE suscripciones ADD COLUMN cortesia_pro_hasta DATE;
ALTER TABLE suscripciones ADD COLUMN cortesia_pro_motivo VARCHAR(200);
