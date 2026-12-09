package com.leonardorozza.mvgrreparacionesbackend.legal.manifest.persistence;

import com.leonardorozza.mvgrreparacionesbackend.legal.manifest.core.LegalManifestIssueCode;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Exact V41 repair-event delta; legal catalogs and older profiles remain independently frozen. */
final class LegalV41RepairReadySchema {
    static final String FLYWAY_SCRIPT = "V41__repair_ready_email.sql";
    // Measured on canonical PostgreSQL 18.7 C/en_US.utf8, migrated and logical-restored fixtures.
    static final int FLYWAY_CHECKSUM = -1164692805;
    static final String MIGRATED = "33d507f5e4847f5f9ffa0d331088363386b5d3ccb1641dcd54a25d3943e28561";
    static final String RESTORED = "5cdc0819477235e30989ba0e238207d2f9376f5dd3efd2ec9c705fa60dbc009b";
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
                WHERE n.nspname='public' AND c.relname IN ('reparacion_email_eventos')),
              'dependencies', (SELECT jsonb_agg(jsonb_build_array(c.relname,c.relkind,c.relpersistence,c.relrowsecurity,
                  c.relforcerowsecurity,c.relispartition,c.relowner=(SELECT relowner FROM pg_class WHERE oid='public.flyway_schema_history'::regclass),
                  EXISTS(SELECT 1 FROM pg_inherits i WHERE i.inhrelid=c.oid OR i.inhparent=c.oid),
                  EXISTS(SELECT 1 FROM pg_rewrite r WHERE r.ev_class=c.oid),
                  EXISTS(SELECT 1 FROM pg_policy p WHERE p.polrelid=c.oid)))
                FROM pg_class c WHERE c.oid='public.reparaciones'::regclass),
              'columns', (SELECT jsonb_agg(jsonb_build_array(c.relname,a.attnum,a.attname,
                  format_type(a.atttypid,a.atttypmod),a.attnotnull,a.attidentity,a.attgenerated,a.attisdropped,
                  a.attstorage,a.attcompression,(SELECT array_agg(opt ORDER BY ord) FROM unnest(a.attoptions) WITH ORDINALITY attopt(opt,ord) /* PG18 pgdg per-column creation stamp, not schema */ WHERE opt !~ '^pg_attver=[0-9]+$'),a.attndims,a.attislocal,a.attinhcount,a.atthasmissing,a.attmissingval,cn.nspname,co.collname,pg_get_expr(d.adbin,d.adrelid),
                  (SELECT jsonb_agg(jsonb_build_array(acl.grantee=c.relowner,acl.grantor=c.relowner,acl.privilege_type,acl.is_grantable)
                      ORDER BY acl.grantee=c.relowner,acl.grantor=c.relowner,acl.privilege_type,acl.is_grantable)
                    FROM aclexplode(a.attacl) acl))
                  ORDER BY c.relname,a.attnum)
                FROM pg_attribute a JOIN pg_class c ON c.oid=a.attrelid JOIN pg_namespace n ON n.oid=c.relnamespace
                LEFT JOIN pg_attrdef d ON d.adrelid=a.attrelid AND d.adnum=a.attnum
                LEFT JOIN pg_collation co ON co.oid=a.attcollation LEFT JOIN pg_namespace cn ON cn.oid=co.collnamespace
                WHERE n.nspname='public' AND c.relname IN ('reparacion_email_eventos') AND a.attnum>0),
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
                WHERE n.nspname='public' AND (c.relname='reparacion_email_eventos' OR (c.relname='reparaciones' AND k.conname='uq_reparaciones_id_taller'))),
              'indexes', (SELECT jsonb_agg(jsonb_build_array(c.relname,idx.relname,idx.relkind,idx.relpersistence,
                  am.amname,idx.reloptions,idx.relowner=(SELECT relowner FROM pg_class WHERE oid='public.flyway_schema_history'::regclass),i.indisunique,i.indnullsnotdistinct,i.indisprimary,i.indisexclusion,
                  i.indimmediate,i.indisclustered,i.indisvalid,i.indcheckxmin,i.indisready,i.indislive,i.indisreplident,
                  i.indnatts,i.indnkeyatts,i.indkey::text,i.indcollation::text,(SELECT jsonb_agg(jsonb_build_array(onsp.nspname,opc.opcname) ORDER BY ord) FROM unnest(i.indclass::oid[]) WITH ORDINALITY cls(oid,ord) JOIN pg_opclass opc ON opc.oid=cls.oid JOIN pg_namespace onsp ON onsp.oid=opc.opcnamespace),i.indoption::text,
                  pg_get_indexdef(i.indexrelid)) ORDER BY c.relname,idx.relname)
                FROM pg_index i JOIN pg_class c ON c.oid=i.indrelid JOIN pg_class idx ON idx.oid=i.indexrelid
                JOIN pg_namespace n ON n.oid=c.relnamespace JOIN pg_am am ON am.oid=idx.relam
                WHERE n.nspname='public' AND (c.relname='reparacion_email_eventos' OR (c.relname='reparaciones' AND idx.relname='uq_reparaciones_id_taller'))),
              'triggers', (SELECT jsonb_agg(jsonb_build_array(n.nspname,c.relname,t.tgname,t.tgenabled,
                  t.tgparentid<>0,t.tgtype,t.tgnargs,encode(t.tgargs,'escape'),t.tgdeferrable,t.tginitdeferred,
                  t.tgoldtable,t.tgnewtable,t.tgattr::text,pg_get_triggerdef(t.oid,true)) ORDER BY c.relname,t.tgname)
                FROM pg_trigger t JOIN pg_class c ON c.oid=t.tgrelid JOIN pg_namespace n ON n.oid=c.relnamespace
                WHERE n.nspname='public' AND c.relname='reparacion_email_eventos' AND NOT t.tgisinternal)
            )::text
            """;

    private LegalV41RepairReadySchema() { }

    /** Called after exact V41 history selection; reads only catalog metadata. */
    static void verify(JdbcTemplate jdbc) {
        String observed = snapshot(jdbc);
        if (!MIGRATED.equals(observed) && !RESTORED.equals(observed)) incompatible();
    }

    /** Every older history must exclude the table and the named repair key/index delta. */
    static void verifyAbsent(JdbcTemplate jdbc, String schema) {
        Boolean present = jdbc.queryForObject("""
                SELECT EXISTS (
                  SELECT 1 FROM pg_catalog.pg_class c JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace
                   WHERE n.nspname=? AND c.relname IN ('reparacion_email_eventos','uq_reparaciones_id_taller')
                ) OR EXISTS (
                  SELECT 1 FROM pg_catalog.pg_constraint k
                    JOIN pg_catalog.pg_class c ON c.oid=k.conrelid
                    JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace
                   WHERE n.nspname=? AND c.relname='reparaciones' AND k.conname='uq_reparaciones_id_taller'
                )
                """, Boolean.class, schema, schema);
        if (!Boolean.FALSE.equals(present)) incompatible();
    }

    /** Diagnostic fingerprints expose no repair/event rows and normalize only generated RI names. */
    static String snapshot(JdbcTemplate jdbc) {
        String raw = jdbc.queryForObject(SQL, String.class);
        if (raw == null) incompatible();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static void incompatible() {
        throw new LegalEditorialOperationalException(LegalManifestIssueCode.SCHEMA_DRIFT, "database/schema");
    }
}
