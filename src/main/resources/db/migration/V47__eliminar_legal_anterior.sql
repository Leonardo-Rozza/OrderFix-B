-- V47: remove the previous legal evidence ledger (V27-V30) now that consent lives in V46.
--
-- Fail closed: both acceptance tables are locked first and the migration aborts, before dropping
-- anything, when either holds a row. The migration is transactional.
-- The other tables need no check: acceptance documents, metadata and legal_idempotencia_resultados
-- cannot exist without a batch or acceptance (NOT NULL foreign keys), legal_idempotencia_sin_actos only
-- records retries that accepted nothing, and publications/requirements are texts nobody accepted.

-- Dropping these objects needs exclusive locks on users and talleres. During a rolling deploy the
-- previous instance still reads them: give up after a few seconds instead of queueing every login.
SET LOCAL lock_timeout = '5s';

LOCK TABLE public.legal_aceptacion_lotes, public.legal_aceptaciones IN ACCESS EXCLUSIVE MODE;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM public.legal_aceptacion_lotes)
       OR EXISTS (SELECT 1 FROM public.legal_aceptaciones) THEN
        RAISE EXCEPTION 'V47 cancelada: legal_aceptacion_lotes o legal_aceptaciones contienen filas; conserve la evidencia antes de eliminar el modulo legal anterior.'
            USING ERRCODE = 'P0047';
    END IF;
END;
$$;

-- The only live function that named dropped tables. Same definition as V33 without the old ledger
-- branches (and without the already dropped reparacion_foto_atestaciones name).
CREATE OR REPLACE FUNCTION public.cuenta_cierre_guard_v33() RETURNS TRIGGER
LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE
    v_taller BIGINT; v_parent BIGINT; v_estado TEXT;
    v_new JSONB; v_old JSONB; v_gracia BOOLEAN:=FALSE; v_owner BOOLEAN:=FALSE;
BEGIN
    IF TG_TABLE_SCHEMA<>'public' THEN RAISE EXCEPTION 'tabla de cuenta invalida' USING ERRCODE='P0033'; END IF;

    IF TG_TABLE_NAME='talleres' THEN
        IF TG_OP='INSERT' THEN
            IF NEW.cierre_estado<>'ABIERTO' OR NEW.cierre_version<>0 OR NEW.cierre_referencia IS NOT NULL
              OR NEW.cierre_confirmado_en IS NOT NULL OR NEW.cierre_reversible_hasta IS NOT NULL
              OR NEW.cierre_eliminacion_prevista_en IS NOT NULL THEN
                RAISE EXCEPTION 'estado inicial de cuenta invalido' USING ERRCODE='P0033';
            END IF;
            RETURN NEW;
        END IF;
        v_taller:=OLD.id;
        IF TG_OP='UPDATE' THEN
            IF NEW.id IS DISTINCT FROM OLD.id THEN RAISE EXCEPTION 'pertenencia de cuenta inmutable' USING ERRCODE='P0033'; END IF;
            IF (NEW.cierre_estado,NEW.cierre_version,NEW.cierre_referencia,NEW.cierre_confirmado_en,
                NEW.cierre_reversible_hasta,NEW.cierre_eliminacion_prevista_en) IS DISTINCT FROM
               (OLD.cierre_estado,OLD.cierre_version,OLD.cierre_referencia,OLD.cierre_confirmado_en,
                OLD.cierre_reversible_hasta,OLD.cierre_eliminacion_prevista_en) THEN
                IF NOT public.cuenta_cierre_exclusivo_v33(v_taller) OR OLD.cierre_version=9223372036854775807
                  OR NEW.cierre_version<>OLD.cierre_version+1
                  OR (to_jsonb(NEW)-ARRAY['cierre_estado','cierre_version','cierre_referencia','cierre_confirmado_en',
                      'cierre_reversible_hasta','cierre_eliminacion_prevista_en','updated_at']) IS DISTINCT FROM
                     (to_jsonb(OLD)-ARRAY['cierre_estado','cierre_version','cierre_referencia','cierre_confirmado_en',
                      'cierre_reversible_hasta','cierre_eliminacion_prevista_en','updated_at'])
                  OR NOT ((OLD.cierre_estado='ABIERTO' AND NEW.cierre_estado='RESTRINGIDO' AND OLD.activo)
                       OR (OLD.cierre_estado='RESTRINGIDO' AND NEW.cierre_estado='ABIERTO' AND OLD.activo)) THEN
                    RAISE EXCEPTION 'transicion de cuenta no autorizada' USING ERRCODE='P0033';
                END IF;
                -- The deferred history/anchor pair validates reference, generation and exact dates.
                RETURN NEW;
            END IF;
        END IF;
    ELSIF TG_TABLE_NAME IN ('reparacion_fotos','presupuesto_items','auth_tokens') THEN
        IF TG_OP='DELETE' THEN v_taller:=OLD.taller_id;
        ELSE
            IF TG_TABLE_NAME='reparacion_fotos' THEN
                SELECT r.taller_id INTO v_parent FROM public.reparaciones r WHERE r.id=NEW.reparacion_id;
            ELSIF TG_TABLE_NAME='presupuesto_items' THEN
                SELECT p.taller_id INTO v_parent FROM public.presupuestos p WHERE p.id=NEW.presupuesto_id;
            ELSE
                SELECT u.taller_id INTO v_parent FROM public.users u WHERE u.id=NEW.user_id;
            END IF;
            IF v_parent IS NULL OR (NEW.taller_id IS NOT NULL AND NEW.taller_id<>v_parent)
              OR (TG_OP='UPDATE' AND OLD.taller_id IS DISTINCT FROM v_parent) THEN
                RAISE EXCEPTION 'pertenencia de cuenta inmutable' USING ERRCODE='P0033';
            END IF;
            NEW.taller_id:=v_parent; v_taller:=v_parent;
        END IF;
    ELSIF TG_TABLE_NAME IN ('subscription_provider_links','subscription_payments') THEN
        IF TG_OP='DELETE' THEN v_parent:=OLD.suscripcion_id; ELSE v_parent:=NEW.suscripcion_id; END IF;
        IF TG_OP='UPDATE' AND NEW.suscripcion_id IS DISTINCT FROM OLD.suscripcion_id THEN
            RAISE EXCEPTION 'pertenencia de cuenta inmutable' USING ERRCODE='P0033';
        END IF;
        SELECT s.taller_id INTO v_taller FROM public.suscripciones s WHERE s.id=v_parent;
    ELSIF TG_TABLE_NAME IN ('users','clientes','equipos','reparaciones','repuestos','articulos','presupuestos','cobros',
            'taller_qr_cobro','suscripciones','cuenta_reautenticaciones','cuenta_exportaciones',
            'reparacion_fotos_privadas') THEN
        IF TG_OP='DELETE' THEN v_taller:=OLD.taller_id; ELSE v_taller:=NEW.taller_id; END IF;
        IF TG_OP='UPDATE' AND NEW.taller_id IS DISTINCT FROM OLD.taller_id THEN
            RAISE EXCEPTION 'pertenencia de cuenta inmutable' USING ERRCODE='P0033';
        END IF;
    ELSE RAISE EXCEPTION 'tabla de cuenta invalida' USING ERRCODE='P0033';
    END IF;

    v_estado:=public.cuenta_cierre_estado_v33(v_taller);
    IF v_estado='ABIERTO' THEN
        IF TG_TABLE_NAME='talleres' AND TG_OP='DELETE' THEN
            -- Preserve the existing QR CASCADE, while the anchor is still visible to its own guard.
            DELETE FROM public.taller_qr_cobro WHERE taller_id=v_taller;
        END IF;
        IF TG_OP='DELETE' THEN RETURN OLD; ELSE RETURN NEW; END IF;
    END IF;

    SELECT t.activo AND t.cierre_estado='RESTRINGIDO' AND clock_timestamp()>=t.cierre_confirmado_en
           AND clock_timestamp()<t.cierre_reversible_hasta INTO v_gracia
      FROM public.talleres t WHERE t.id=v_taller;

    -- Avoid serializing potentially large encrypted exports/QR bytea as JSON in a trigger.
    IF TG_TABLE_NAME='cuenta_exportaciones' THEN
        IF TG_OP='DELETE' THEN
            IF OLD.estado IN ('FAILED','EXPIRED','REVOKED') AND OLD.snapshot_cipher IS NULL
              AND OLD.archive_cipher IS NULL AND cardinality(OLD.foto_ids)=0 AND OLD.lease_id IS NULL
              AND OLD.lease_hasta IS NULL AND OLD.actualizada_en<clock_timestamp()-INTERVAL '7 days' THEN RETURN OLD; END IF;
            RAISE EXCEPTION 'operacion no disponible durante el cierre' USING ERRCODE='P0033';
        END IF;
        IF TG_OP='UPDATE' AND NEW.estado IN ('FAILED','EXPIRED','REVOKED')
          AND NEW.snapshot_cipher IS NULL AND NEW.archive_cipher IS NULL AND cardinality(NEW.foto_ids)=0
          AND NEW.lease_id IS NULL AND NEW.lease_hasta IS NULL AND NEW.actualizada_en>=OLD.actualizada_en
          AND (NEW.id,NEW.user_id,NEW.taller_id,NEW.token_version,NEW.session_hash,NEW.request_hash,
               NEW.creada_en,NEW.expira_en,NEW.intentos,NEW.capturada_en) IS NOT DISTINCT FROM
              (OLD.id,OLD.user_id,OLD.taller_id,OLD.token_version,OLD.session_hash,OLD.request_hash,
               OLD.creada_en,OLD.expira_en,OLD.intentos,OLD.capturada_en) THEN RETURN NEW; END IF;
        RAISE EXCEPTION 'operacion no disponible durante el cierre' USING ERRCODE='P0033';
    ELSIF TG_TABLE_NAME='taller_qr_cobro' THEN
        RAISE EXCEPTION 'operacion no disponible durante el cierre' USING ERRCODE='P0033';
    END IF;
    IF TG_OP<>'DELETE' THEN v_new:=to_jsonb(NEW); END IF;
    IF TG_OP<>'INSERT' THEN v_old:=to_jsonb(OLD); END IF;

    IF TG_TABLE_NAME='users' AND TG_OP='UPDATE' THEN
        IF (v_new-ARRAY['token_version','active','password']) IS NOT DISTINCT FROM (v_old-ARRAY['token_version','active','password'])
          AND NEW.token_version>=OLD.token_version AND NOT (NEW.active AND NOT OLD.active)
          AND (NEW.password IS NOT DISTINCT FROM OLD.password OR
               (v_gracia AND OLD.role='ADMIN' AND OLD.active AND OLD.email_verificado AND NEW.token_version>OLD.token_version))
          THEN RETURN NEW; END IF;
    ELSIF TG_TABLE_NAME='auth_tokens' THEN
        IF TG_OP='DELETE' THEN RETURN OLD; END IF;
        SELECT u.active AND u.email_verificado AND u.role='ADMIN' INTO v_owner
          FROM public.users u WHERE u.id=NEW.user_id AND u.taller_id=v_taller;
        IF v_gracia AND v_owner AND NEW.tipo='RESET_PASSWORD' AND
          (TG_OP='INSERT' OR (TG_OP='UPDATE' AND OLD.usado_en IS NULL AND NEW.usado_en IS NOT NULL
           AND (v_new-'usado_en') IS NOT DISTINCT FROM (v_old-'usado_en'))) THEN RETURN NEW; END IF;
    ELSIF TG_TABLE_NAME='cuenta_reautenticaciones' THEN
        IF TG_OP='DELETE' THEN RETURN OLD; END IF;
        SELECT u.active AND u.email_verificado AND u.role='ADMIN' AND u.token_version=NEW.token_version INTO v_owner
          FROM public.users u WHERE u.id=NEW.user_id AND u.taller_id=v_taller;
        IF v_gracia AND v_owner AND NEW.proposito='DESCARGAR_EXPORTACION'
          AND NEW.expira_en<=(SELECT t.cierre_reversible_hasta FROM public.talleres t WHERE t.id=v_taller)
          AND (TG_OP='INSERT' OR (TG_OP='UPDATE' AND OLD.usada_en IS NULL AND NEW.usada_en IS NOT NULL
           AND (v_new-'usada_en') IS NOT DISTINCT FROM (v_old-'usada_en'))) THEN RETURN NEW; END IF;
    ELSIF TG_TABLE_NAME='reparacion_fotos_privadas' AND TG_OP='UPDATE' THEN
        -- Existing V30 identity and transition guards still run after this admission.
        IF (v_new-ARRAY['estado','lease_id','lease_hasta','asset_id','asset_version']) IS NOT DISTINCT FROM
           (v_old-ARRAY['estado','lease_id','lease_hasta','asset_id','asset_version'])
          AND NEW.lease_id IS NULL AND NEW.lease_hasta IS NULL
          AND ((NEW.estado=OLD.estado AND NEW.asset_id IS NOT DISTINCT FROM OLD.asset_id AND NEW.asset_version IS NOT DISTINCT FROM OLD.asset_version)
            OR (NEW.estado IN ('EXPIRADA','FALLIDA','LIMPIEZA_PENDIENTE') AND NEW.asset_id IS NOT DISTINCT FROM OLD.asset_id AND NEW.asset_version IS NOT DISTINCT FROM OLD.asset_version)
            OR (NEW.estado='ELIMINADA' AND OLD.estado='LIMPIEZA_PENDIENTE' AND NEW.asset_id IS NULL AND NEW.asset_version IS NULL)) THEN RETURN NEW; END IF;
    ELSIF TG_TABLE_NAME='suscripciones' AND TG_OP='UPDATE' THEN
        IF (v_new-ARRAY['mp_status','mp_preapproval_id','mp_payer_id','mp_external_reference','mp_checkout_init_point',
                'mp_next_payment_at','mp_last_payment_at','mp_last_authorized_payment_id','proximo_cobro','updated_at','plan','estado'])
            IS NOT DISTINCT FROM
           (v_old-ARRAY['mp_status','mp_preapproval_id','mp_payer_id','mp_external_reference','mp_checkout_init_point',
                'mp_next_payment_at','mp_last_payment_at','mp_last_authorized_payment_id','proximo_cobro','updated_at','plan','estado'])
          AND (OLD.mp_preapproval_id IS NULL OR NEW.mp_preapproval_id IS NOT DISTINCT FROM OLD.mp_preapproval_id)
          AND (OLD.mp_external_reference IS NULL OR NEW.mp_external_reference IS NOT DISTINCT FROM OLD.mp_external_reference)
          AND ((NEW.plan,NEW.estado) IS NOT DISTINCT FROM (OLD.plan,OLD.estado)
            OR (NEW.plan='FREE' AND NEW.estado='ACTIVA' AND lower(btrim(NEW.mp_status)) IN ('canceled','cancelled')
                AND NEW.proximo_cobro IS NULL AND NEW.mp_next_payment_at IS NULL)) THEN RETURN NEW; END IF;
    ELSIF TG_TABLE_NAME='subscription_provider_links' AND TG_OP='UPDATE' THEN
        IF (v_new-ARRAY['external_subscription_id','checkout_url','status','is_current','updated_at',
                'last_reconciled_at','last_reconciliation_status','last_reconciliation_error']) IS NOT DISTINCT FROM
           (v_old-ARRAY['external_subscription_id','checkout_url','status','is_current','updated_at',
                'last_reconciled_at','last_reconciliation_status','last_reconciliation_error'])
          AND (OLD.external_subscription_id IS NULL OR NEW.external_subscription_id IS NOT DISTINCT FROM OLD.external_subscription_id)
          AND NOT (NEW.is_current AND NOT OLD.is_current) THEN RETURN NEW; END IF;
    ELSIF TG_TABLE_NAME='subscription_payments' THEN
        -- This is an observation ledger, not an entitlement. Subscription promotion remains blocked above.
        IF TG_OP='INSERT' OR (TG_OP='UPDATE' AND
           (v_new-ARRAY['external_payment_id','amount','currency','invoice_status','payment_status','status_detail','summarized',
                'retry_attempt','debit_at','provider_created_at','provider_modified_at','updated_at']) IS NOT DISTINCT FROM
           (v_old-ARRAY['external_payment_id','amount','currency','invoice_status','payment_status','status_detail','summarized',
                'retry_attempt','debit_at','provider_created_at','provider_modified_at','updated_at'])
           AND (OLD.external_payment_id IS NULL OR NEW.external_payment_id IS NOT DISTINCT FROM OLD.external_payment_id)) THEN RETURN NEW; END IF;
    END IF;
    RAISE EXCEPTION 'operacion no disponible durante el cierre' USING ERRCODE='P0033';
END;
$$;

-- V29 identity-immutability triggers on live tables.
DROP TRIGGER trg_legal_users_identidad_inmutable_v29 ON public.users;
DROP TRIGGER trg_legal_talleres_identidad_inmutable_v29 ON public.talleres;

-- Tables, children first and without CASCADE so an unexpected dependency fails the migration.
-- Their triggers, indexes, constraints and owned sequences go with them.
DROP TABLE public.legal_aceptacion_documentos;
DROP TABLE public.legal_aceptacion_metadatos_cifrados;
DROP TABLE public.legal_documento_reemplazo_anteriores;
DROP TABLE public.legal_documento_reemplazo_sucesoras;
DROP TABLE public.legal_documento_transiciones;
DROP TABLE public.legal_documento_vigentes;
DROP TABLE public.legal_idempotencia_resultados;
DROP TABLE public.legal_idempotencia_sin_actos_referencias;
DROP TABLE public.legal_requisito_agregado_scopes;
DROP TABLE public.legal_requisito_audiencias;
DROP TABLE public.legal_requisito_conjunto_miembros;
DROP TABLE public.legal_requisito_conjuntos_actuales;
DROP TABLE public.legal_requisito_documentos;
DROP TABLE public.legal_requisito_transiciones;
DROP TABLE public.legal_aceptacion_metadatos;
DROP TABLE public.legal_aceptaciones;
DROP TABLE public.legal_documento_contextos;
DROP TABLE public.legal_idempotencia_sin_actos;
DROP TABLE public.legal_publicacion_documentos;
DROP TABLE public.legal_publicacion_requisitos;
DROP TABLE public.legal_requisito_conjuntos;
DROP TABLE public.legal_aceptacion_lotes;
DROP TABLE public.legal_documento_versiones;
DROP TABLE public.legal_requisito_versiones;
DROP TABLE public.legal_documento_lineas;
DROP TABLE public.legal_documento_reemplazo_lotes;
DROP TABLE public.legal_requisito_agregados;
DROP TABLE public.legal_requisito_lineas;
DROP TABLE public.legal_publicaciones;

-- Orphaned functions of the previous ledger (V27-V29), by explicit signature.
DROP FUNCTION public.legal_aceptacion_agregado_constraint_guard();
DROP FUNCTION public.legal_aceptacion_constraint_guard();
DROP FUNCTION public.legal_aceptacion_documento_insert_guard();
DROP FUNCTION public.legal_aceptacion_insert_guard();
DROP FUNCTION public.legal_aceptacion_lote_insert_guard();
DROP FUNCTION public.legal_bloquear_dependencias_publicacion(p_publicacion_id uuid);
DROP FUNCTION public.legal_bloquear_publicacion_abierta(p_publicacion_id uuid);
DROP FUNCTION public.legal_bloquear_publicacion_sellada(p_publicacion_id uuid);
DROP FUNCTION public.legal_conjuntos_actuales_constraint_guard();
DROP FUNCTION public.legal_documento_slot_insert_guard();
DROP FUNCTION public.legal_documento_transicion_after_insert();
DROP FUNCTION public.legal_documento_transicion_before_insert();
DROP FUNCTION public.legal_documento_version_insert_guard();
DROP FUNCTION public.legal_exigir_lock_editorial_v28();
DROP FUNCTION public.legal_exigir_lock_idempotente_v29(p_operacion character varying, p_route_template character varying, p_scope_hmac character varying, p_idempotency_key_hmac character varying);
DROP FUNCTION public.legal_exigir_publicacion_abierta_columna();
DROP FUNCTION public.legal_exigir_publicacion_doc_contexto_abierta();
DROP FUNCTION public.legal_exigir_publicacion_req_audiencia_abierta();
DROP FUNCTION public.legal_exigir_publicacion_req_documento_abierta();
DROP FUNCTION public.legal_fila_es_transaccion_actual(p_xmin xid);
DROP FUNCTION public.legal_idempotencia_insert_guard();
DROP FUNCTION public.legal_idempotencia_sin_actos_constraint_guard_v29();
DROP FUNCTION public.legal_idempotencia_sin_actos_insert_guard_v29();
DROP FUNCTION public.legal_idempotencia_sin_actos_mutation_guard_v29();
DROP FUNCTION public.legal_idempotencia_sin_actos_ref_delete_guard_v29();
DROP FUNCTION public.legal_idempotencia_sin_actos_ref_insert_guard_v29();
DROP FUNCTION public.legal_idempotencia_sin_actos_ref_update_guard_v29();
DROP FUNCTION public.legal_idempotencia_tupla_guard_v29();
DROP FUNCTION public.legal_idempotencia_update_delete_guard();
DROP FUNCTION public.legal_metadata_cifrada_insert_guard();
DROP FUNCTION public.legal_metadata_cifrada_update_guard();
DROP FUNCTION public.legal_metadata_header_insert_guard();
DROP FUNCTION public.legal_metadata_header_update_guard();
DROP FUNCTION public.legal_publicacion_constraint_guard();
DROP FUNCTION public.legal_publicacion_insert_guard();
DROP FUNCTION public.legal_publicacion_update_guard();
DROP FUNCTION public.legal_publicacion_update_statement_guard();
DROP FUNCTION public.legal_read_committed_statement_guard();
DROP FUNCTION public.legal_rechazar_update_delete();
DROP FUNCTION public.legal_rechazar_update_identidad_cuenta_v29();
DROP FUNCTION public.legal_reemplazo_constraint_guard();
DROP FUNCTION public.legal_reemplazo_lote_after_update();
DROP FUNCTION public.legal_reemplazo_lote_before_update();
DROP FUNCTION public.legal_reemplazo_lote_insert_guard();
DROP FUNCTION public.legal_reemplazo_miembro_insert_guard();
DROP FUNCTION public.legal_requisito_actual_insert_guard();
DROP FUNCTION public.legal_requisito_agregado_constraint_guard();
DROP FUNCTION public.legal_requisito_agregado_insert_guard();
DROP FUNCTION public.legal_requisito_agregado_scope_insert_guard();
DROP FUNCTION public.legal_requisito_transicion_after_insert();
DROP FUNCTION public.legal_requisito_transicion_before_insert();
DROP FUNCTION public.legal_requisito_version_insert_guard();
DROP FUNCTION public.legal_slots_constraint_guard();
DROP FUNCTION public.legal_validar_aceptacion(p_aceptacion_id uuid);
DROP FUNCTION public.legal_validar_conjuntos_actuales();
DROP FUNCTION public.legal_validar_idempotencia_sin_actos_v29(p_resultado_id uuid);
DROP FUNCTION public.legal_validar_lote_aceptacion(p_lote_id uuid);
DROP FUNCTION public.legal_validar_publicacion_sellada(p_publicacion_id uuid);
DROP FUNCTION public.legal_validar_reemplazo_estructura(p_lote_id uuid);
DROP FUNCTION public.legal_validar_requisito_agregado(p_agregado_id uuid);
DROP FUNCTION public.legal_validar_requisito_agregado_actual(p_agregado_id uuid);
DROP FUNCTION public.legal_validar_slots_documentales();
DROP FUNCTION public.legal_version_update_interno_guard();

-- Kept on purpose: V30/V35/V37/V45 photo and deletion guards still call it.
COMMENT ON FUNCTION public.legal_exigir_read_committed() IS
    'Raises 25001 unless the transaction runs at READ COMMITTED. Kept after V47: the private photo guards (V30/V45), the photo deletion receipt guards (V35) and the operational deletion guard (V37) call it.';
