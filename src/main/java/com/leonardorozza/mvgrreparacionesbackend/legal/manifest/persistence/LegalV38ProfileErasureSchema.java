package com.leonardorozza.mvgrreparacionesbackend.legal.manifest.persistence;

import com.leonardorozza.mvgrreparacionesbackend.legal.manifest.core.LegalManifestIssueCode;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/** Exact V38 profile suppression capability; older resources and fingerprint constants remain frozen. */
public final class LegalV38ProfileErasureSchema {
    static final String FLYWAY_SCRIPT = "V38__supresion_perfil_cuenta.sql";
    // Measured with LegalV38SchemaSnapshot on isolated PostgreSQL 18.7 and logical restore.
    static final int FLYWAY_CHECKSUM = 1871846062;
    static final List<String> TABLES = List.of("cuenta_perfil_bajas", "cuenta_perfil_baja_contextos");
    static final String ENTRY_SIGNATURE = "public.cuenta_cierre_suprimir_perfil_v38(uuid,bigint,uuid)";
    private static final String TABLE_NAMES = "'cuenta_perfil_bajas','cuenta_perfil_baja_contextos','users','talleres','taller_qr_cobro'";
    static final Profile MIGRATED = new Profile(
            LegalV27ImportInventory.EXPECTED_CATALOG,
            LegalV27EditorialInventory.EXPECTED_CATALOG,
            new LegalV29AcceptanceInventory.CatalogFingerprint(
                    12, "28c4c52db8902f5097d957b7f7ad1263e7398eec719c482816e5ed41e194adb5",
                    125, "1b2af7407adbff4f9236d83dc1f0a93627cfe295647a6dfe6e745da5614a4c1b",
                    206, "46c58ea5df81f067d9dff6f265b2575af1680a52a341b2b76f988076e4acf644",
                    43, "f67d6a99f2c90d9b2e31b3b82f0b0a05201dbec2da1d089ccb08f4e5be347235",
                    53, "735bef4f4132e612f1448cadf039dc9ac351c377b30d4cc93b5841e22ae36ca1",
                    5, "7df57cfa66f5f92adc282732fc09a25a1a76407665b20793f7e729fd8712cdbf"),
            List.of(
                    "35b445b31dac877cc722f7d31e922e918c5013232543def8fca9958e23b84998",
                    "386eb44fc40025f0885d3b5be8c03689c22d2f3819bd941f200a6bf2b6f9dd99",
                    "ffbefd70727d2a53d6b06a80f6083751784de22354aa76e10d6a9a86755290db",
                    "6c17e904bd3f8df07e7f614ac7562aee433eafd8e03392ea6318f243f46a5333",
                    "5037d2fc2c246bd05e6fd7e6866e2074764428625ce0b824a97da2dd955ebe55",
                    "4c39617ebcb5dcb8fb0c0e9da996e2b4cd3ad5fadac77f50eec44ce8054d9506"));
    static final Profile RESTORED = new Profile(
            LegalRestoredV37Catalogs.IMPORT,
            LegalRestoredV37Catalogs.EDITORIAL,
            new LegalV29AcceptanceInventory.CatalogFingerprint(
                    12, "28c4c52db8902f5097d957b7f7ad1263e7398eec719c482816e5ed41e194adb5",
                    125, "1b2af7407adbff4f9236d83dc1f0a93627cfe295647a6dfe6e745da5614a4c1b",
                    206, "de635e73d058ac4658461a5b5078e3578272283a6e5779e9fe3db4a349a251e6",
                    43, "f67d6a99f2c90d9b2e31b3b82f0b0a05201dbec2da1d089ccb08f4e5be347235",
                    53, "735bef4f4132e612f1448cadf039dc9ac351c377b30d4cc93b5841e22ae36ca1",
                    5, "7df57cfa66f5f92adc282732fc09a25a1a76407665b20793f7e729fd8712cdbf"),
            List.of(
                    "99f50fd8ee8d824d5e5107c054cc97fd9b047877941362b20ad5968cb4dc5bc9",
                    "da15e442f7b0b62bf2ecfa58646fb101c959df0dec8a2195376935007225222c",
                    "ffbefd70727d2a53d6b06a80f6083751784de22354aa76e10d6a9a86755290db",
                    "6c17e904bd3f8df07e7f614ac7562aee433eafd8e03392ea6318f243f46a5333",
                    "07d3255f1d255c85af4170c3581def6d40dd3137a2bf92360b22784c5abe2e5e",
                    "4c39617ebcb5dcb8fb0c0e9da996e2b4cd3ad5fadac77f50eec44ce8054d9506"));

    // Measured independently on exact V43 PostgreSQL 18.7 clean/upgrade and logical restore; no historical profile is widened.
    static final Profile MIGRATED_V43 = new Profile(
            new LegalV27ImportInventory.CatalogFingerprint(
                    12, "d3b0a50cb6cbdf0a0a8eab97bd10ae0e1f8e605ce009c6083ae77e1827257ad9",
                    93, "71ce2628bcac127f8798bbd5098563c8bd3a43c8fc505bd7794dfaa726ae96a7",
                    180, "c62e1dd7b8e5ba63ca2c8e1fe79712a73e28c0fbb75f3dc34522d56febaa400f",
                    29, "ee9a36b55f028f0b0cd4dd0a0b7901c6cd4332b9ced20c4a0027b63b1ce6d9a9",
                    6, "308609421640e4120de7cf8621a605b541287c0808e9b44ca0f64f782df2874e"),
            new LegalV27EditorialInventory.CatalogFingerprint(
                    19, "75d5f6e901a16eee4c17b0f3cde6f1306870ff60d01f2d07960e9dbb74b53c91",
                    130, "96f80a77a192335c8a3dc5b8c37ad493426502a98d401c83b13059de853ce705",
                    246, "d06f5058c6b996fcc5f4aa6cc44604156d2a990a7729bddafb3eab825f7af782",
                    58, "45acb1d403c0d12a78734e220ef57b8b813618ef165cda2107fd1c8f7a24abea",
                    10, "51080ba2c1cf9351dc94dc61ba6f303ae8e2234748b5d4738bc8d6c33f10b860"),
            new LegalV29AcceptanceInventory.CatalogFingerprint(
                    12, "28c4c52db8902f5097d957b7f7ad1263e7398eec719c482816e5ed41e194adb5",
                    125, "1b2af7407adbff4f9236d83dc1f0a93627cfe295647a6dfe6e745da5614a4c1b",
                    206, "46c58ea5df81f067d9dff6f265b2575af1680a52a341b2b76f988076e4acf644",
                    43, "f67d6a99f2c90d9b2e31b3b82f0b0a05201dbec2da1d089ccb08f4e5be347235",
                    53, "735bef4f4132e612f1448cadf039dc9ac351c377b30d4cc93b5841e22ae36ca1",
                    5, "7df57cfa66f5f92adc282732fc09a25a1a76407665b20793f7e729fd8712cdbf"),
            List.of(
                    "93c0fb4c8580885d29ea523c41b23d056dc71f82792c7ac8be8f683ba054e8d7",
                    "861b5579f13e101d4b9bd4a0e805622c9ab70a573183fb968a6d2538d173c242",
                    "ffbefd70727d2a53d6b06a80f6083751784de22354aa76e10d6a9a86755290db",
                    "6c17e904bd3f8df07e7f614ac7562aee433eafd8e03392ea6318f243f46a5333",
                    "5037d2fc2c246bd05e6fd7e6866e2074764428625ce0b824a97da2dd955ebe55",
                    "4c39617ebcb5dcb8fb0c0e9da996e2b4cd3ad5fadac77f50eec44ce8054d9506"));

    // Measured independently on exact V43 PostgreSQL 18.7 clean/upgrade and logical restore; no historical profile is widened.
    static final Profile RESTORED_V43 = new Profile(
            new LegalV27ImportInventory.CatalogFingerprint(
                    12, "d3b0a50cb6cbdf0a0a8eab97bd10ae0e1f8e605ce009c6083ae77e1827257ad9",
                    93, "71ce2628bcac127f8798bbd5098563c8bd3a43c8fc505bd7794dfaa726ae96a7",
                    180, "12c52834681d065c5573a47998a8d9193ee4e3fa20b30f4f5bbc11cd1de634e9",
                    29, "abeac5efc129a5703ad4a2a82d83683c04baeec57b1252314e412813749474c9",
                    6, "308609421640e4120de7cf8621a605b541287c0808e9b44ca0f64f782df2874e"),
            new LegalV27EditorialInventory.CatalogFingerprint(
                    19, "75d5f6e901a16eee4c17b0f3cde6f1306870ff60d01f2d07960e9dbb74b53c91",
                    130, "96f80a77a192335c8a3dc5b8c37ad493426502a98d401c83b13059de853ce705",
                    246, "ca1b9d934733ebf7757cbc59053b5b56506469dc9be5f244edf0d5d783ea3826",
                    58, "6d966b87423b214ef58c1976009cef8b5b99234664ee374aa5aec3cf54b47a36",
                    10, "51080ba2c1cf9351dc94dc61ba6f303ae8e2234748b5d4738bc8d6c33f10b860"),
            new LegalV29AcceptanceInventory.CatalogFingerprint(
                    12, "28c4c52db8902f5097d957b7f7ad1263e7398eec719c482816e5ed41e194adb5",
                    125, "1b2af7407adbff4f9236d83dc1f0a93627cfe295647a6dfe6e745da5614a4c1b",
                    206, "de635e73d058ac4658461a5b5078e3578272283a6e5779e9fe3db4a349a251e6",
                    43, "f67d6a99f2c90d9b2e31b3b82f0b0a05201dbec2da1d089ccb08f4e5be347235",
                    53, "735bef4f4132e612f1448cadf039dc9ac351c377b30d4cc93b5841e22ae36ca1",
                    5, "7df57cfa66f5f92adc282732fc09a25a1a76407665b20793f7e729fd8712cdbf"),
            List.of(
                    "2da178dc9ef1f7f42c0a540cc8373b0b414496ff23cd8ced1b635facc83659fe",
                    "74c837f6ad1b72e6555fc1190d42c8ed31d514f1d2ae52381df3dfae5de4429b",
                    "ffbefd70727d2a53d6b06a80f6083751784de22354aa76e10d6a9a86755290db",
                    "6c17e904bd3f8df07e7f614ac7562aee433eafd8e03392ea6318f243f46a5333",
                    "07d3255f1d255c85af4170c3581def6d40dd3137a2bf92360b22784c5abe2e5e",
                    "4c39617ebcb5dcb8fb0c0e9da996e2b4cd3ad5fadac77f50eec44ce8054d9506"));

    private static final String SQL = """
            SELECT pg_catalog.jsonb_build_object(
              'tables', (SELECT jsonb_agg(jsonb_build_array(c.relname,c.relkind,c.relpersistence,c.relrowsecurity,
                  c.relforcerowsecurity,c.relispartition,c.relreplident,c.reloptions,
                  c.relowner=(SELECT relowner FROM pg_class WHERE oid='public.flyway_schema_history'::regclass),
                  EXISTS(SELECT 1 FROM pg_inherits i WHERE i.inhrelid=c.oid OR i.inhparent=c.oid),
                  EXISTS(SELECT 1 FROM pg_rewrite r WHERE r.ev_class=c.oid),
                  EXISTS(SELECT 1 FROM pg_policy p WHERE p.polrelid=c.oid),
                  (CASE WHEN c.relname<>'taller_qr_cobro' THEN (SELECT jsonb_agg(jsonb_build_array(a.grantee=c.relowner,a.grantor=c.relowner,a.privilege_type,a.is_grantable)
                      ORDER BY a.grantee=c.relowner,a.grantor=c.relowner,a.privilege_type,a.is_grantable)
                    FROM aclexplode(COALESCE(c.relacl,acldefault('r',c.relowner))) a) ELSE NULL END)) ORDER BY c.relname)
                FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
                WHERE n.nspname='public' AND c.relname IN ('cuenta_perfil_bajas','cuenta_perfil_baja_contextos','taller_qr_cobro')),
              'columns', (SELECT jsonb_agg(jsonb_build_array(c.relname,a.attnum,a.attname,
                  format_type(a.atttypid,a.atttypmod),a.attnotnull,a.attidentity,a.attgenerated,a.attisdropped,
                  a.attstorage,a.attcompression,(SELECT array_agg(opt ORDER BY ord) FROM unnest(a.attoptions) WITH ORDINALITY attopt(opt,ord) /* PG18 pgdg per-column creation stamp, not schema */ WHERE opt !~ '^pg_attver=[0-9]+$'),cn.nspname,co.collname,pg_get_expr(d.adbin,d.adrelid),
                  (SELECT jsonb_agg(jsonb_build_array(acl.grantee=c.relowner,acl.grantor=c.relowner,acl.privilege_type,acl.is_grantable)
                      ORDER BY acl.grantee=c.relowner,acl.grantor=c.relowner,acl.privilege_type,acl.is_grantable)
                    FROM aclexplode(a.attacl) acl WHERE c.relname<>'taller_qr_cobro'))
                  ORDER BY c.relname,a.attnum)
                FROM pg_attribute a JOIN pg_class c ON c.oid=a.attrelid JOIN pg_namespace n ON n.oid=c.relnamespace
                LEFT JOIN pg_attrdef d ON d.adrelid=a.attrelid AND d.adnum=a.attnum
                LEFT JOIN pg_collation co ON co.oid=a.attcollation LEFT JOIN pg_namespace cn ON cn.oid=co.collnamespace
                WHERE n.nspname='public' AND c.relname IN ('cuenta_perfil_bajas','cuenta_perfil_baja_contextos','taller_qr_cobro') AND a.attnum>0),
              'constraints', (SELECT jsonb_agg(jsonb_build_array(c.relname,k.conname,k.contype,k.convalidated,
                  k.condeferrable,k.condeferred,k.conislocal,k.coninhcount,k.connoinherit,pg_get_constraintdef(k.oid,true),
                  (SELECT jsonb_agg(jsonb_build_array(tn.nspname,tr.relname,t.tgenabled,t.tgtype,t.tgdeferrable,
                      t.tginitdeferred,t.tgparentid<>0,t.tgnargs,encode(t.tgargs,'escape'),t.tgattr::text,
                      pg_get_expr(t.tgqual,t.tgrelid),pn.nspname,p.proname,oidvectortypes(p.proargtypes))
                      ORDER BY tn.nspname,tr.relname,t.tgtype,pn.nspname,p.proname)
                    FROM pg_trigger t JOIN pg_class tr ON tr.oid=t.tgrelid JOIN pg_namespace tn ON tn.oid=tr.relnamespace
                    JOIN pg_proc p ON p.oid=t.tgfoid JOIN pg_namespace pn ON pn.oid=p.pronamespace
                    WHERE t.tgconstraint=k.oid AND t.tgisinternal)) ORDER BY c.relname,k.conname)
                FROM pg_constraint k JOIN pg_class c ON c.oid=k.conrelid JOIN pg_namespace n ON n.oid=c.relnamespace
                WHERE n.nspname='public' AND c.relname IN ('cuenta_perfil_bajas','cuenta_perfil_baja_contextos','taller_qr_cobro')),
              'indexes', (SELECT jsonb_agg(jsonb_build_array(c.relname,idx.relname,idx.relkind,idx.relpersistence,
                  am.amname,idx.reloptions,i.indisunique,i.indnullsnotdistinct,i.indisprimary,i.indisexclusion,
                  i.indimmediate,i.indisclustered,i.indisvalid,i.indcheckxmin,i.indisready,i.indislive,i.indisreplident,
                  i.indnatts,i.indnkeyatts,i.indkey::text,i.indcollation::text,i.indclass::text,i.indoption::text,
                  pg_get_indexdef(i.indexrelid)) ORDER BY c.relname,idx.relname)
                FROM pg_index i JOIN pg_class c ON c.oid=i.indrelid JOIN pg_class idx ON idx.oid=i.indexrelid
                JOIN pg_namespace n ON n.oid=c.relnamespace JOIN pg_am am ON am.oid=idx.relam
                WHERE n.nspname='public' AND c.relname IN ('cuenta_perfil_bajas','cuenta_perfil_baja_contextos','taller_qr_cobro')),
              'triggers', (SELECT jsonb_agg(jsonb_build_array(n.nspname,c.relname,t.tgname,t.tgenabled,
                  t.tgparentid<>0,t.tgtype,t.tgnargs,encode(t.tgargs,'escape'),t.tgdeferrable,t.tginitdeferred,
                  t.tgoldtable,t.tgnewtable,t.tgattr::text,pg_get_triggerdef(t.oid,true)) ORDER BY c.relname,t.tgname)
                FROM pg_trigger t JOIN pg_class c ON c.oid=t.tgrelid JOIN pg_namespace n ON n.oid=c.relnamespace
                WHERE n.nspname='public' AND c.relname IN (%s) AND NOT t.tgisinternal),
              'functions', (SELECT jsonb_agg(jsonb_build_array(p.proname,oidvectortypes(p.proargtypes),
                  pg_get_function_result(p.oid),l.lanname,p.prokind,p.prosecdef,p.provolatile,p.proparallel,
                  p.proisstrict,p.proleakproof,p.proconfig,p.proretset,p.provariadic,p.proallargtypes,
                  p.proargmodes,p.proargnames,p.pronargdefaults,p.procost,p.prorows,p.prosupport=0,p.probin,p.prosrc,
                  p.proowner=(SELECT relowner FROM pg_class WHERE oid='public.flyway_schema_history'::regclass),
                  (SELECT jsonb_agg(jsonb_build_array(a.grantee=p.proowner,a.grantor=p.proowner,a.privilege_type,a.is_grantable)
                      ORDER BY a.grantee=p.proowner,a.grantor=p.proowner,a.privilege_type,a.is_grantable)
                    FROM aclexplode(COALESCE(p.proacl,acldefault('f',p.proowner))) a
                    WHERE NOT (p.proname='cuenta_cierre_suprimir_perfil_v38' AND a.grantee<>0 AND a.grantee<>p.proowner)))
                  ORDER BY p.proname,oidvectortypes(p.proargtypes))
                FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace JOIN pg_language l ON l.oid=p.prolang
                WHERE n.nspname='public' AND p.proname ~ '_v38$')
            )::text
            """.formatted(TABLE_NAMES);

    private LegalV38ProfileErasureSchema() { }

    /** Accredit before the SQL entry; this does not confer EXECUTE or authorize a target workshop. */
    public static void require(JdbcTemplate jdbc) {
        var verifier = new LegalV29AcceptanceSchemaVerifier(Objects.requireNonNull(jdbc), "public");
        verifier.verify();
        int version = verifier.workshopClosureSchemaVersion();
        if (version != 38 && version != 39 && version != 40 && version != 41 && version != 42 && version != 43 && version != 44) incompatible();
    }

    /** Called only after V29's base/function checks; no recursive runtime dispatch. */
    static void verify(JdbcTemplate jdbc) {
        var observed = profileSnapshot(jdbc);
        // Never combine migrated and restored fragments into an unmeasured third profile.
        if (!MIGRATED.equals(observed) && !RESTORED.equals(observed)) incompatible();
        verifyEntryGrants(jdbc);
    }

    /** Exact V43-only paired catalogs; never mix independently accepted fragments. */
    static void verifyV43(JdbcTemplate jdbc) {
        var observed = profileSnapshot(jdbc);
        String paidMetadata = LegalV43PaidSubscriptionSchema.snapshot(jdbc);
        boolean migrated = MIGRATED_V43.equals(observed)
                && LegalV43PaidSubscriptionSchema.MIGRATED_METADATA.equals(paidMetadata);
        boolean restored = RESTORED_V43.equals(observed)
                && LegalV43PaidSubscriptionSchema.RESTORED_METADATA.equals(paidMetadata);
        if (!migrated && !restored) incompatible();
        verifyEntryGrants(jdbc);
    }

    private static void verifyEntryGrants(JdbcTemplate jdbc) {
        Boolean unsafe = jdbc.queryForObject("""
                SELECT EXISTS (
                  SELECT 1 FROM pg_catalog.pg_proc p JOIN pg_catalog.pg_namespace n ON n.oid=p.pronamespace
                    CROSS JOIN LATERAL pg_catalog.aclexplode(COALESCE(p.proacl,pg_catalog.acldefault('f',p.proowner))) a
                   WHERE n.nspname='public'
                     AND p.proname IN ('cuenta_cierre_borrar_lote_v37','cuenta_cierre_suprimir_perfil_v38')
                     AND (a.grantee=0 OR a.grantor<>p.proowner OR a.privilege_type<>'EXECUTE'
                       OR (a.grantee<>p.proowner AND a.is_grantable)))
                """, Boolean.class);
        if (!Boolean.FALSE.equals(unsafe)) incompatible();
    }

    static boolean acceptsImport(JdbcTemplate jdbc, String schema, LegalV27ImportInventory.CatalogFingerprint catalog) {
        if (hasExactV43OrV44History(jdbc, schema)) {
            return MIGRATED_V43.importCatalog().equals(catalog) || RESTORED_V43.importCatalog().equals(catalog);
        }
        return (MIGRATED.importCatalog().equals(catalog) || RESTORED.importCatalog().equals(catalog))
                && hasExactHistory(jdbc, schema);
    }

    static boolean acceptsEditorial(JdbcTemplate jdbc, String schema, LegalV27EditorialInventory.CatalogFingerprint catalog) {
        if (hasExactV43OrV44History(jdbc, schema)) {
            return MIGRATED_V43.editorialCatalog().equals(catalog) || RESTORED_V43.editorialCatalog().equals(catalog);
        }
        return (MIGRATED.editorialCatalog().equals(catalog) || RESTORED.editorialCatalog().equals(catalog))
                && hasExactHistory(jdbc, schema);
    }

    static boolean acceptsLegal(LegalV29AcceptanceInventory.CatalogFingerprint catalog) {
        return MIGRATED.legalCatalog().equals(catalog) || RESTORED.legalCatalog().equals(catalog);
    }

    static boolean acceptsPhotos(String catalog) {
        return MIGRATED.deltas().get(4).equals(catalog) || RESTORED.deltas().get(4).equals(catalog);
    }

    static boolean acceptsLegalV43(LegalV29AcceptanceInventory.CatalogFingerprint catalog) {
        return MIGRATED_V43.legalCatalog().equals(catalog) || RESTORED_V43.legalCatalog().equals(catalog);
    }

    static boolean acceptsPhotosV43(String catalog) {
        return MIGRATED_V43.deltas().get(4).equals(catalog) || RESTORED_V43.deltas().get(4).equals(catalog);
    }

    private static boolean hasExactV43OrV44History(JdbcTemplate jdbc, String schema) {
        if (!"public".equals(schema)) return false;
        try {
            int version = new LegalV29AcceptanceSchemaVerifier(jdbc, schema).workshopClosureSchemaVersion();
            return version == 43 || version == 44;
        } catch (LegalEditorialOperationalException failure) {
            if (failure.issue().code() == LegalManifestIssueCode.SCHEMA_DRIFT) return false;
            throw failure;
        }
    }

    private static boolean hasExactHistory(JdbcTemplate jdbc, String schema) {
        if (!"public".equals(schema)) return false;
        try {
            int version = new LegalV29AcceptanceSchemaVerifier(jdbc, schema).workshopClosureSchemaVersion();
            return version == 38 || version == 39 || version == 40 || version == 41 || version == 42;
        } catch (LegalEditorialOperationalException failure) {
            if (failure.issue().code() == LegalManifestIssueCode.SCHEMA_DRIFT) return false;
            throw failure;
        }
    }

    /** Diagnostics expose catalog digests only, never account/evidence rows or private context. */
    static Profile profileSnapshot(JdbcTemplate jdbc) {
        return new Profile(new LegalV27ImportSchemaVerifier(jdbc,"public").snapshot().catalog(),
                new LegalEditorialSchemaVerifier(jdbc,"public").snapshot().catalog(),
                new LegalV29AcceptanceSchemaVerifier(jdbc,"public").snapshot().catalog(),
                List.of(LegalV33ClosureSchema.snapshot(jdbc),LegalV34ClosureSchema.snapshot(jdbc),
                        LegalV35PhotoDeletionSchema.snapshot(jdbc),LegalV37OperationalDeletionSchema.snapshot(jdbc),
                        LegalPrivatePhotoSchema.snapshot(jdbc),snapshot(jdbc)));
    }

    static String snapshot(JdbcTemplate jdbc) {
        String catalog = jdbc.queryForObject(SQL, String.class);
        if (catalog == null) incompatible();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(catalog.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException("SHA-256 no está disponible"); }
    }

    record Profile(LegalV27ImportInventory.CatalogFingerprint importCatalog,
                   LegalV27EditorialInventory.CatalogFingerprint editorialCatalog,
                   LegalV29AcceptanceInventory.CatalogFingerprint legalCatalog, List<String> deltas) {
        Profile { deltas = List.copyOf(deltas); }
    }

    private static void incompatible() {
        throw new LegalEditorialOperationalException(LegalManifestIssueCode.SCHEMA_DRIFT,"database/schema");
    }
}
