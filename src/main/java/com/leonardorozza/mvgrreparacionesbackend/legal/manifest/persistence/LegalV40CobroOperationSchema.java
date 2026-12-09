package com.leonardorozza.mvgrreparacionesbackend.legal.manifest.persistence;

import com.leonardorozza.mvgrreparacionesbackend.legal.manifest.core.LegalManifestIssueCode;
import org.springframework.jdbc.core.JdbcTemplate;

/** Exact additive operation identity; historical legal capabilities remain unchanged. */
final class LegalV40CobroOperationSchema {
    static final String FLYWAY_SCRIPT = "V40__cobro_operacion_id.sql";
    // Measured on isolated PostgreSQL 18.7 by CobroOperationMigrationIT.
    static final int FLYWAY_CHECKSUM = 779788376;

    private LegalV40CobroOperationSchema() { }

    static void verify(JdbcTemplate jdbc) {
        Boolean exact = jdbc.queryForObject("""
                SELECT count(*) = 1
                  FROM pg_catalog.pg_class r
                  JOIN pg_catalog.pg_namespace n ON n.oid=r.relnamespace
                  JOIN pg_catalog.pg_attribute a ON a.attrelid=r.oid AND a.attname='operacion_id'
                  JOIN pg_catalog.pg_constraint k ON k.conrelid=r.oid
                    AND k.conname='uq_cobros_taller_reparacion_operacion'
                  JOIN pg_catalog.pg_index i ON i.indexrelid=k.conindid AND i.indrelid=r.oid
                  JOIN pg_catalog.pg_class idx ON idx.oid=i.indexrelid
                  JOIN pg_catalog.pg_am am ON am.oid=idx.relam
                 WHERE n.nspname='public' AND r.relname='cobros'
                   AND r.relkind='r' AND r.relpersistence='p' AND NOT r.relispartition
                   AND NOT r.relrowsecurity AND NOT r.relforcerowsecurity
                   AND r.relowner=(SELECT relowner FROM pg_catalog.pg_class
                                    WHERE oid='public.flyway_schema_history'::regclass)
                   AND a.attnum>0 AND NOT a.attisdropped AND NOT a.attnotnull
                   AND a.atttypid='pg_catalog.uuid'::regtype AND a.atttypmod=-1 AND a.attndims=0
                   AND a.attidentity='' AND a.attgenerated='' AND NOT a.atthasdef
                   AND a.attislocal AND a.attinhcount=0 AND NOT a.atthasmissing AND a.attmissingval IS NULL
                   AND a.attcollation=0 AND a.attacl IS NULL
                   AND NOT EXISTS (SELECT 1 FROM pg_catalog.pg_attrdef d
                                   WHERE d.adrelid=r.oid AND d.adnum=a.attnum)
                   AND k.contype='u' AND k.convalidated AND NOT k.condeferrable AND NOT k.condeferred
                   AND k.conislocal AND k.coninhcount=0 AND k.conparentid=0
                   AND pg_catalog.pg_get_constraintdef(k.oid,true)='UNIQUE (taller_id, reparacion_id, operacion_id)'
                   AND idx.relname='uq_cobros_taller_reparacion_operacion'
                   AND idx.relnamespace=r.relnamespace AND idx.relowner=r.relowner
                   AND idx.relkind='i' AND idx.relpersistence='p' AND idx.reloptions IS NULL
                   AND am.amname='btree' AND i.indisunique AND i.indimmediate
                   AND i.indisvalid AND i.indisready AND i.indislive
                   AND NOT i.indnullsnotdistinct AND NOT i.indisprimary AND NOT i.indisexclusion
                   AND NOT i.indisclustered AND NOT i.indisreplident AND NOT i.indcheckxmin
                   AND i.indnatts=3 AND i.indnkeyatts=3 AND i.indpred IS NULL AND i.indexprs IS NULL
                   AND i.indoption::text='0 0 0' AND i.indcollation::text='0 0 0'
                   AND pg_catalog.pg_get_indexdef(i.indexrelid)=
                       'CREATE UNIQUE INDEX uq_cobros_taller_reparacion_operacion ON public.cobros USING btree (taller_id, reparacion_id, operacion_id)'
                """, Boolean.class);
        if (!Boolean.TRUE.equals(exact)) {
            throw new LegalEditorialOperationalException(LegalManifestIssueCode.SCHEMA_DRIFT, "database/schema");
        }
    }
}
