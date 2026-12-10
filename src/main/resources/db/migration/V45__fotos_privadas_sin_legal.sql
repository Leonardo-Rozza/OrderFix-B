-- V45: private photos no longer depend on the legal evidence ledger.
-- The attestation becomes a timestamp on the photo row (actor = user_id), idempotency is a client key
-- scoped by workshop, and the HMAC/editorial-lock/attestation-table machinery is removed.
-- Existing rows are preserved: their attestation timestamp is backfilled from their confirmation time.

DROP TABLE reparacion_foto_atestaciones;
DROP FUNCTION foto_atestacion_insert_guard_v30();
DROP TRIGGER ct_foto_privada_completa ON reparacion_fotos_privadas;
DROP FUNCTION foto_privada_completa_v30();

ALTER TABLE reparacion_fotos_privadas
 ADD COLUMN atestacion_confirmada_en TIMESTAMP WITH TIME ZONE,
 ADD COLUMN idempotency_key VARCHAR(128);

-- Row guards (immutability, closure admission, receipts) must not veto the one-off backfill.
ALTER TABLE reparacion_fotos_privadas DISABLE TRIGGER USER;
UPDATE reparacion_fotos_privadas SET atestacion_confirmada_en=confirmado_en;
ALTER TABLE reparacion_fotos_privadas ENABLE TRIGGER USER;

ALTER TABLE reparacion_fotos_privadas
 ALTER COLUMN atestacion_confirmada_en SET NOT NULL,
 DROP CONSTRAINT uk_foto_privada_key,
 DROP COLUMN scope_hmac,
 DROP COLUMN key_hmac,
 DROP COLUMN fingerprint_hmac,
 DROP COLUMN hmac_key_version,
 ADD CONSTRAINT ck_foto_privada_idempotency_key CHECK (idempotency_key IS NULL OR length(btrim(idempotency_key)) BETWEEN 1 AND 128),
 ADD CONSTRAINT uk_foto_privada_idempotency UNIQUE (taller_id,idempotency_key);

CREATE OR REPLACE FUNCTION foto_privada_insert_guard_v30() RETURNS TRIGGER LANGUAGE plpgsql SECURITY INVOKER AS $$
BEGIN
 PERFORM legal_exigir_read_committed();
 IF NEW.object_key <> 'ordenfix-private/' || NEW.id::text OR NEW.reparacion_id IS NULL OR NEW.estado<>'AUTORIZADA' OR NEW.asset_id IS NOT NULL OR NEW.lease_id IS NOT NULL OR NEW.asociada_en IS NOT NULL THEN
   RAISE EXCEPTION 'intencion privada inicial invalida' USING ERRCODE='23514';
 END IF;
 PERFORM 1 FROM users u JOIN talleres t ON t.id=u.taller_id
 WHERE u.id=NEW.user_id AND u.taller_id=NEW.taller_id AND u.role=NEW.rol_wire AND u.active AND t.activo FOR SHARE OF u,t;
 IF NOT FOUND THEN RAISE EXCEPTION 'actor privado no habilitado' USING ERRCODE='23514'; END IF;
 PERFORM 1 FROM reparaciones r WHERE r.id=NEW.reparacion_id AND r.taller_id=NEW.taller_id FOR SHARE;
 IF NOT FOUND THEN RAISE EXCEPTION 'reparacion privada ajena' USING ERRCODE='23514'; END IF;
 NEW.confirmado_en:=statement_timestamp();
 RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION foto_privada_update_guard_v30() RETURNS TRIGGER LANGUAGE plpgsql SECURITY INVOKER AS $$
BEGIN
 IF (NEW.id,NEW.reparacion_original_id,NEW.taller_id,NEW.user_id,NEW.rol_wire,NEW.nombre,NEW.mime_type,NEW.bytes,NEW.sha256,
     NEW.momento,NEW.confirmado_en,NEW.expira_en,NEW.retener_hasta,NEW.object_key,NEW.idempotency_key,NEW.atestacion_confirmada_en)
    IS DISTINCT FROM
    (OLD.id,OLD.reparacion_original_id,OLD.taller_id,OLD.user_id,OLD.rol_wire,OLD.nombre,OLD.mime_type,OLD.bytes,OLD.sha256,
     OLD.momento,OLD.confirmado_en,OLD.expira_en,OLD.retener_hasta,OLD.object_key,OLD.idempotency_key,OLD.atestacion_confirmada_en)
    OR (NEW.reparacion_id IS DISTINCT FROM OLD.reparacion_id AND NOT (NEW.reparacion_id IS NULL AND OLD.estado='ELIMINADA'))
    OR (OLD.asociada_en IS NOT NULL AND NEW.asociada_en IS DISTINCT FROM OLD.asociada_en)
    OR (OLD.asset_id IS NOT NULL AND NEW.estado<>'ELIMINADA' AND (NEW.asset_id,NEW.asset_version) IS DISTINCT FROM (OLD.asset_id,OLD.asset_version)) THEN
   RAISE EXCEPTION 'identidad privada inmutable' USING ERRCODE='23514';
 END IF;
 IF NEW.estado<>OLD.estado AND NOT (
    (OLD.estado='AUTORIZADA' AND NEW.estado IN ('SUBIDA','EXPIRADA','FALLIDA','LIMPIEZA_PENDIENTE')) OR
    (OLD.estado='SUBIDA' AND NEW.estado IN ('ASOCIADA','EXPIRADA','FALLIDA','LIMPIEZA_PENDIENTE')) OR
    (OLD.estado='ASOCIADA' AND NEW.estado='LIMPIEZA_PENDIENTE') OR
    (OLD.estado IN ('EXPIRADA','FALLIDA') AND NEW.estado='LIMPIEZA_PENDIENTE') OR
    (OLD.estado='LIMPIEZA_PENDIENTE' AND NEW.estado='ELIMINADA')) THEN
   RAISE EXCEPTION 'transicion privada invalida' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END;
$$;
