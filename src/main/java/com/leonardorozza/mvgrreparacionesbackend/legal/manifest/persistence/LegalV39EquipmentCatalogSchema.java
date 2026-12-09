package com.leonardorozza.mvgrreparacionesbackend.legal.manifest.persistence;

import com.leonardorozza.mvgrreparacionesbackend.legal.manifest.core.LegalManifestIssueCode;
import org.springframework.jdbc.core.JdbcTemplate;

/** Additive equipment catalog; no new legal capability or execution privileges. */
final class LegalV39EquipmentCatalogSchema {
    static final String FLYWAY_SCRIPT = "V39__ampliar_tipos_equipo.sql";
    static final int FLYWAY_CHECKSUM = 636108922;
    // Measured on isolated PostgreSQL 18.7, never inferred from production metadata.
    private static final String MIGRATED_CHECK = "CHECK (tipo::text = ANY (ARRAY['CELULAR'::character varying, 'NOTEBOOK'::character varying, 'CONSOLA'::character varying, 'PC_ESCRITORIO'::character varying, 'MONITOR'::character varying, 'TV'::character varying, 'OTRO'::character varying, 'TABLET'::character varying, 'JOYSTICK'::character varying]::text[]))";

    private static final String RESTORED_CHECK = "CHECK (tipo::text = ANY (ARRAY['CELULAR'::character varying::text, 'NOTEBOOK'::character varying::text, 'CONSOLA'::character varying::text, 'PC_ESCRITORIO'::character varying::text, 'MONITOR'::character varying::text, 'TV'::character varying::text, 'OTRO'::character varying::text, 'TABLET'::character varying::text, 'JOYSTICK'::character varying::text]))";

    private LegalV39EquipmentCatalogSchema() { }

    static void verify(JdbcTemplate jdbc) {
        var definitions = jdbc.queryForList("""
                SELECT pg_catalog.pg_get_constraintdef(k.oid,true)
                  FROM pg_catalog.pg_constraint k
                  JOIN pg_catalog.pg_class c ON c.oid=k.conrelid
                  JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace
                 WHERE n.nspname='public' AND c.relname='equipos' AND k.conname='ck_equipos_tipo'
                   AND k.contype='c' AND k.convalidated AND NOT k.condeferrable AND NOT k.condeferred
                   AND k.conislocal AND k.coninhcount=0 AND NOT k.connoinherit
                """, String.class);
        if (definitions.size() != 1 || (!MIGRATED_CHECK.equals(definitions.getFirst()) && !RESTORED_CHECK.equals(definitions.getFirst()))) {
            throw new LegalEditorialOperationalException(LegalManifestIssueCode.SCHEMA_DRIFT, "database/schema");
        }
    }
}
