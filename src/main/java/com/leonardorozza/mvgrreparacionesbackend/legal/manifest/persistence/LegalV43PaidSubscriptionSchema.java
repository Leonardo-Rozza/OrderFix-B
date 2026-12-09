package com.leonardorozza.mvgrreparacionesbackend.legal.manifest.persistence;

import com.leonardorozza.mvgrreparacionesbackend.legal.manifest.core.LegalManifestIssueCode;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Exact V43 paid-evidence metadata; historical schema profiles remain independently frozen. */
final class LegalV43PaidSubscriptionSchema {
    static final String FLYWAY_SCRIPT = "V43__pro_paid_period_cancellation.sql";
    // Calculated with Flyway on the final immutable migration, never inferred from a production database.
    static final int FLYWAY_CHECKSUM = -315764055;

    static final String MIGRATED_METADATA = "a108427d59fa8db37f700fe29e8ae17a749b4b268f76c2a2c8aac533e5600656";
    static final String RESTORED_METADATA = "d2e03328b1caf8c47fb759bf0793c544a04154486b8009f26f3c9744dd4f2aab";

    private static final String SQL = """
            SELECT pg_catalog.jsonb_build_object(
              'tables', (SELECT jsonb_agg(jsonb_build_array(c.relname,c.relkind,c.relpersistence,c.relrowsecurity,
                  c.relforcerowsecurity,c.relispartition,c.relreplident,c.reloptions,
                  c.relowner=(SELECT relowner FROM pg_class WHERE oid='public.flyway_schema_history'::regclass),
                  EXISTS(SELECT 1 FROM pg_inherits i WHERE i.inhrelid=c.oid OR i.inhparent=c.oid),
                  EXISTS(SELECT 1 FROM pg_rewrite r WHERE r.ev_class=c.oid),
                  EXISTS(SELECT 1 FROM pg_policy p WHERE p.polrelid=c.oid),
                  (SELECT jsonb_agg(jsonb_build_array(a.grantee=c.relowner,a.grantor=c.relowner,a.privilege_type,a.is_grantable)
                      ORDER BY a.grantee=c.relowner,a.grantor=c.relowner,a.privilege_type,a.is_grantable)
                    FROM aclexplode(COALESCE(c.relacl,acldefault('r',c.relowner))) a)) ORDER BY c.relname)
                FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
                WHERE n.nspname='public' AND c.relname IN ('suscripciones','subscription_provider_links','subscription_payments')),
              'dependencies', (SELECT jsonb_agg(jsonb_build_array(c.relname,c.relkind,c.relpersistence,c.relrowsecurity,
                  c.relforcerowsecurity,c.relispartition,c.relowner=(SELECT relowner FROM pg_class WHERE oid='public.flyway_schema_history'::regclass),
                  EXISTS(SELECT 1 FROM pg_inherits i WHERE i.inhrelid=c.oid OR i.inhparent=c.oid),
                  EXISTS(SELECT 1 FROM pg_rewrite r WHERE r.ev_class=c.oid),
                  EXISTS(SELECT 1 FROM pg_policy p WHERE p.polrelid=c.oid)))
                FROM pg_class c WHERE c.oid='public.talleres'::regclass),
              'columns', (SELECT jsonb_agg(jsonb_build_array(c.relname,a.attnum,a.attname,
                  format_type(a.atttypid,a.atttypmod),a.attnotnull,a.attidentity,a.attgenerated,a.attisdropped,
                  a.attstorage,a.attcompression,(SELECT array_agg(opt ORDER BY ord) FROM unnest(a.attoptions) WITH ORDINALITY attopt(opt,ord) /* PG18 pgdg per-column creation stamp, not schema */ WHERE opt !~ '^pg_attver=[0-9]+$'),a.attndims,a.attislocal,a.attinhcount,a.atthasmissing,a.attmissingval,cn.nspname,co.collname,pg_get_expr(d.adbin,d.adrelid),
                  (SELECT jsonb_agg(jsonb_build_array(acl.grantee=c.relowner,acl.grantor=c.relowner,acl.privilege_type,acl.is_grantable)
                      ORDER BY acl.grantee=c.relowner,acl.grantor=c.relowner,acl.privilege_type,acl.is_grantable)
                    FROM aclexplode(a.attacl) acl
                      WHERE (c.relname,a.attname) IN (('suscripciones','pro_paid_through'),
                        ('suscripciones','pro_paid_provider_link_id'),('subscription_payments','provider_link_id'),
                        ('subscription_payments','approved_at'),('subscription_provider_links','cancellation_confirmed_at'))))
                  ORDER BY c.relname,a.attnum)
                FROM pg_attribute a JOIN pg_class c ON c.oid=a.attrelid JOIN pg_namespace n ON n.oid=c.relnamespace
                LEFT JOIN pg_attrdef d ON d.adrelid=a.attrelid AND d.adnum=a.attnum
                LEFT JOIN pg_collation co ON co.oid=a.attcollation LEFT JOIN pg_namespace cn ON cn.oid=co.collnamespace
                WHERE n.nspname='public' AND c.relname IN ('suscripciones','subscription_provider_links','subscription_payments') AND a.attnum>0),
              'constraints', (SELECT jsonb_agg(jsonb_build_array(c.relname,k.conname,k.contype,k.convalidated,
                  k.condeferrable,k.condeferred,k.conislocal,k.coninhcount,k.connoinherit,k.conparentid<>0,k.conindid::regclass::text,pg_get_constraintdef(k.oid,true),
                  (SELECT jsonb_agg(jsonb_build_array(tn.nspname,tr.relname,t.tgenabled,t.tgtype,t.tgdeferrable,
                      t.tginitdeferred,t.tgparentid<>0,t.tgnargs,encode(t.tgargs,'escape'),t.tgattr::text,
                      pg_get_expr(t.tgqual,t.tgrelid),pn.nspname,p.proname,oidvectortypes(p.proargtypes),replace(pg_get_triggerdef(t.oid,true),t.tgname,'RI_TRIGGER'))
                      ORDER BY tn.nspname,tr.relname,t.tgtype,pn.nspname,p.proname)
                    FROM pg_trigger t JOIN pg_class tr ON tr.oid=t.tgrelid JOIN pg_namespace tn ON tn.oid=tr.relnamespace
                    JOIN pg_proc p ON p.oid=t.tgfoid JOIN pg_namespace pn ON pn.oid=p.pronamespace
                    WHERE t.tgconstraint=k.oid AND t.tgisinternal)) ORDER BY c.relname,k.conname)
                FROM pg_constraint k JOIN pg_class c ON c.oid=k.conrelid JOIN pg_namespace n ON n.oid=c.relnamespace
                WHERE n.nspname='public' AND c.relname IN ('suscripciones','subscription_provider_links','subscription_payments')),
              'indexes', (SELECT jsonb_agg(jsonb_build_array(c.relname,idx.relname,idx.relkind,idx.relpersistence,
                  am.amname,idx.reloptions,idx.relowner=(SELECT relowner FROM pg_class WHERE oid='public.flyway_schema_history'::regclass),i.indisunique,i.indnullsnotdistinct,i.indisprimary,i.indisexclusion,
                  i.indimmediate,i.indisclustered,i.indisvalid,i.indcheckxmin,i.indisready,i.indislive,i.indisreplident,
                  i.indnatts,i.indnkeyatts,i.indkey::text,i.indcollation::text,(SELECT jsonb_agg(jsonb_build_array(onsp.nspname,opc.opcname) ORDER BY ord) FROM unnest(i.indclass::oid[]) WITH ORDINALITY cls(oid,ord) JOIN pg_opclass opc ON opc.oid=cls.oid JOIN pg_namespace onsp ON onsp.oid=opc.opcnamespace),i.indoption::text,
                  pg_get_indexdef(i.indexrelid)) ORDER BY c.relname,idx.relname)
                FROM pg_index i JOIN pg_class c ON c.oid=i.indrelid JOIN pg_class idx ON idx.oid=i.indexrelid
                JOIN pg_namespace n ON n.oid=c.relnamespace JOIN pg_am am ON am.oid=idx.relam
                WHERE n.nspname='public' AND c.relname IN ('suscripciones','subscription_provider_links','subscription_payments')),
              'triggers', (SELECT jsonb_agg(jsonb_build_array(n.nspname,c.relname,t.tgname,t.tgenabled,
                  t.tgparentid<>0,t.tgtype,t.tgnargs,encode(t.tgargs,'escape'),t.tgdeferrable,t.tginitdeferred,
                  t.tgoldtable,t.tgnewtable,t.tgattr::text,pg_get_triggerdef(t.oid,true)) ORDER BY c.relname,t.tgname)
                FROM pg_trigger t JOIN pg_class c ON c.oid=t.tgrelid JOIN pg_namespace n ON n.oid=c.relnamespace
                WHERE n.nspname='public' AND c.relname IN ('suscripciones','subscription_provider_links','subscription_payments') AND NOT t.tgisinternal),
              'functions', (SELECT jsonb_agg(jsonb_build_array(p.proname,oidvectortypes(p.proargtypes),
                  pg_get_function_result(p.oid),l.lanname,p.prokind,p.prosecdef,p.provolatile,p.proparallel,
                  p.proisstrict,p.proleakproof,p.proconfig,p.proretset,p.provariadic,p.proallargtypes,
                  p.proargmodes,p.proargnames,p.pronargdefaults,p.procost,p.prorows,p.prosupport=0,p.probin,p.prosrc,
                  p.proowner=(SELECT relowner FROM pg_class WHERE oid='public.flyway_schema_history'::regclass),
                  (SELECT jsonb_agg(jsonb_build_array(a.grantee=p.proowner,a.grantor=p.proowner,a.privilege_type,a.is_grantable)
                      ORDER BY a.grantee=p.proowner,a.grantor=p.proowner,a.privilege_type,a.is_grantable)
                    FROM aclexplode(COALESCE(p.proacl,acldefault('f',p.proowner))) a))
                  ORDER BY p.proname,oidvectortypes(p.proargtypes))
                FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace JOIN pg_language l ON l.oid=p.prolang
                WHERE n.nspname='public' AND p.proname IN ('suscripcion_paid_metadata_guard_v43',
                  'subscription_payment_paid_anchor_guard_v43','subscription_provider_terminal_guard_v43'))

            )::text
            """;

    private LegalV43PaidSubscriptionSchema() { }

    /** Catalog-only diagnostic; observing a hash does not accredit it. */
    static String rawSnapshot(JdbcTemplate jdbc) {
        String raw = jdbc.queryForObject(SQL, String.class);
        if (raw == null) incompatible();
        return raw;
    }

    static String snapshot(JdbcTemplate jdbc) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(rawSnapshot(jdbc).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is unavailable", failure);
        }
    }

    /** Paid metadata and the complete closure/erasure catalog must form one measured V43 tuple. */
    static void verify(JdbcTemplate jdbc) {
        LegalV38ProfileErasureSchema.verifyV43(jdbc);
    }

    static void verifyAbsent(JdbcTemplate jdbc, String schema) {
        Boolean present = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM pg_attribute attribute
                  JOIN pg_class relation ON relation.oid=attribute.attrelid
                  JOIN pg_namespace namespace ON namespace.oid=relation.relnamespace
                  WHERE namespace.nspname=? AND NOT attribute.attisdropped AND
                    ((relation.relname='suscripciones' AND attribute.attname IN ('pro_paid_through','pro_paid_provider_link_id'))
                    OR (relation.relname='subscription_payments' AND attribute.attname IN ('provider_link_id','approved_at'))
                    OR (relation.relname='subscription_provider_links' AND attribute.attname='cancellation_confirmed_at')))
                OR EXISTS (SELECT 1 FROM pg_proc function JOIN pg_namespace namespace ON namespace.oid=function.pronamespace
                  WHERE namespace.nspname=? AND function.proname IN ('suscripcion_paid_metadata_guard_v43',
                    'subscription_payment_paid_anchor_guard_v43','subscription_provider_terminal_guard_v43'))
                OR EXISTS (SELECT 1 FROM pg_class relation JOIN pg_namespace namespace ON namespace.oid=relation.relnamespace
                  WHERE namespace.nspname=? AND relation.relname IN ('uq_subscription_provider_link_subscription_v43',
                    'uq_subscription_provider_link_binding_v43','uq_subscription_payment_actual_evidence_v43'))
                OR EXISTS (SELECT 1 FROM pg_constraint constraint_entry
                  JOIN pg_class relation ON relation.oid=constraint_entry.conrelid
                  JOIN pg_namespace namespace ON namespace.oid=relation.relnamespace
                  WHERE namespace.nspname=? AND constraint_entry.conname IN ('ck_suscripcion_paid_metadata_v43',
                    'fk_suscripcion_paid_provider_link_v43','ck_subscription_payment_approved_metadata_v43',
                    'fk_subscription_payment_provider_binding_v43','ck_subscription_provider_cancellation_v43',
                    'uq_subscription_provider_link_subscription_v43','uq_subscription_provider_link_binding_v43'))
                OR EXISTS (SELECT 1 FROM pg_trigger trigger_entry JOIN pg_class relation ON relation.oid=trigger_entry.tgrelid
                  JOIN pg_namespace namespace ON namespace.oid=relation.relnamespace
                  WHERE namespace.nspname=? AND trigger_entry.tgname IN ('zz_suscripcion_paid_v43',
                    'zz_subscription_payment_paid_anchor_v43','zz_subscription_provider_terminal_v43'))
                """, Boolean.class, schema, schema, schema, schema, schema);
        if (!Boolean.FALSE.equals(present)) incompatible();
    }

    private static void incompatible() {
        throw new LegalEditorialOperationalException(LegalManifestIssueCode.SCHEMA_DRIFT, "database/schema");
    }
}
