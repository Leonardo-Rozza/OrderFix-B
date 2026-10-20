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
    // Measured with LegalV38SchemaSnapshot on isolated PostgreSQL 16.15 and logical restore.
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
                    100, "7f2a9fd6df89df1edc9efd21945db18cbf15b842180c844737703ff202fea646",
                    43, "f67d6a99f2c90d9b2e31b3b82f0b0a05201dbec2da1d089ccb08f4e5be347235",
                    53, "735bef4f4132e612f1448cadf039dc9ac351c377b30d4cc93b5841e22ae36ca1",
                    5, "7df57cfa66f5f92adc282732fc09a25a1a76407665b20793f7e729fd8712cdbf"),
            List.of(
                    "3124f708dce7280e628fb844b9ad1e0b1bcc1b46dae93eb4a36a30bb3573eca0",
                    "d85cd057703c8cf2c5edb9917c004b696df38bda63d2ef4eb4a9fb5af3df79ef",
                    "1f87ce70ba546cdf7174c0d4363b57f09c5f7eee5ed2d4dcdc3c50dcfee3d4cd",
                    "8286a4003e05b279f250fed4323e618ed9de3d6bf0b1d42c459095551fe8fff1",
                    "a2c4a2bab28fc63dc3a3465967edfa7f3f9c36ecf8adc0cdcef305af415350cf",
                    "e32a46e7f9ed5434f3cd2b8c3789f659cdffb15576319c7268be6721c75b11be"));
    static final Profile RESTORED = new Profile(
            LegalRestoredV37Catalogs.IMPORT,
            LegalRestoredV37Catalogs.EDITORIAL,
            new LegalV29AcceptanceInventory.CatalogFingerprint(
                    12, "28c4c52db8902f5097d957b7f7ad1263e7398eec719c482816e5ed41e194adb5",
                    125, "1b2af7407adbff4f9236d83dc1f0a93627cfe295647a6dfe6e745da5614a4c1b",
                    100, "cb327581c9af8910b3e94b98d2bb814973c4dc651a248ec9aa9a9e29cfbb2925",
                    43, "f67d6a99f2c90d9b2e31b3b82f0b0a05201dbec2da1d089ccb08f4e5be347235",
                    53, "735bef4f4132e612f1448cadf039dc9ac351c377b30d4cc93b5841e22ae36ca1",
                    5, "7df57cfa66f5f92adc282732fc09a25a1a76407665b20793f7e729fd8712cdbf"),
            List.of(
                    "a80e65b90eb3a15243b70784cfb3351e7f9e6a7fe925615b04c9b7ff28effed1",
                    "651d041810178a4819d0b74911fff38eb525fc28f1edef774640f8b61ec02829",
                    "1f87ce70ba546cdf7174c0d4363b57f09c5f7eee5ed2d4dcdc3c50dcfee3d4cd",
                    "8286a4003e05b279f250fed4323e618ed9de3d6bf0b1d42c459095551fe8fff1",
                    "30ea186928151a86bc29f2fe9bfb541794a8a794d77d0070193d5cfdf355e578",
                    "e32a46e7f9ed5434f3cd2b8c3789f659cdffb15576319c7268be6721c75b11be"));

    // Measured independently on exact V43 PG16 clean/upgrade and logical restore; no historical profile is widened.
    static final Profile MIGRATED_V43 = new Profile(
            new LegalV27ImportInventory.CatalogFingerprint(
                    12, "d3b0a50cb6cbdf0a0a8eab97bd10ae0e1f8e605ce009c6083ae77e1827257ad9",
                    93, "71ce2628bcac127f8798bbd5098563c8bd3a43c8fc505bd7794dfaa726ae96a7",
                    97, "359366a916255d91e4de547eb4476d236b307c984495490071f1b54920936475",
                    29, "e85176c8a84aa7cbf52b5051b8a73981529e29955cf5a49127e20f7cbe3205e3",
                    6, "308609421640e4120de7cf8621a605b541287c0808e9b44ca0f64f782df2874e"),
            new LegalV27EditorialInventory.CatalogFingerprint(
                    19, "75d5f6e901a16eee4c17b0f3cde6f1306870ff60d01f2d07960e9dbb74b53c91",
                    130, "96f80a77a192335c8a3dc5b8c37ad493426502a98d401c83b13059de853ce705",
                    130, "6a8fc7a5420cff41c3e4dabb337f9e09fa5b56de0f734d04bd1947d474f0a135",
                    58, "5024229e141e5286f873a1ebff14ded20c289e2d487863ed7bd6c8b0e906ed96",
                    10, "51080ba2c1cf9351dc94dc61ba6f303ae8e2234748b5d4738bc8d6c33f10b860"),
            new LegalV29AcceptanceInventory.CatalogFingerprint(
                    12, "28c4c52db8902f5097d957b7f7ad1263e7398eec719c482816e5ed41e194adb5",
                    125, "1b2af7407adbff4f9236d83dc1f0a93627cfe295647a6dfe6e745da5614a4c1b",
                    100, "7f2a9fd6df89df1edc9efd21945db18cbf15b842180c844737703ff202fea646",
                    43, "f67d6a99f2c90d9b2e31b3b82f0b0a05201dbec2da1d089ccb08f4e5be347235",
                    53, "735bef4f4132e612f1448cadf039dc9ac351c377b30d4cc93b5841e22ae36ca1",
                    5, "7df57cfa66f5f92adc282732fc09a25a1a76407665b20793f7e729fd8712cdbf"),
            List.of(
                    "d1bbcbc8b18850a67fd7d732c7d069906127eddf768bc00029f39b9a0d17a466",
                    "41e7088c8ca24697c673730cd897dd94752e8a9a67b795761479f9d81bf7efb5",
                    "1f87ce70ba546cdf7174c0d4363b57f09c5f7eee5ed2d4dcdc3c50dcfee3d4cd",
                    "8286a4003e05b279f250fed4323e618ed9de3d6bf0b1d42c459095551fe8fff1",
                    "a2c4a2bab28fc63dc3a3465967edfa7f3f9c36ecf8adc0cdcef305af415350cf",
                    "e32a46e7f9ed5434f3cd2b8c3789f659cdffb15576319c7268be6721c75b11be"));

    // Measured independently on exact V43 PG16 clean/upgrade and logical restore; no historical profile is widened.
    static final Profile RESTORED_V43 = new Profile(
            new LegalV27ImportInventory.CatalogFingerprint(
                    12, "d3b0a50cb6cbdf0a0a8eab97bd10ae0e1f8e605ce009c6083ae77e1827257ad9",
                    93, "71ce2628bcac127f8798bbd5098563c8bd3a43c8fc505bd7794dfaa726ae96a7",
                    97, "1f1be3cb84257e53627750ebe40699874aba19b9c3c5dfaed3d47d142145eaf0",
                    29, "da03775969cf6c3695fa8ef10553f7e895a3019b2ed625efae672ebbb88ab20c",
                    6, "308609421640e4120de7cf8621a605b541287c0808e9b44ca0f64f782df2874e"),
            new LegalV27EditorialInventory.CatalogFingerprint(
                    19, "75d5f6e901a16eee4c17b0f3cde6f1306870ff60d01f2d07960e9dbb74b53c91",
                    130, "96f80a77a192335c8a3dc5b8c37ad493426502a98d401c83b13059de853ce705",
                    130, "929b6329536c0f0ea22e00a458db5845be9722e0cedbdad319a66e2f4d395218",
                    58, "d2233bdaacc69c01ed19ebcb7dfe46ca34249891fe8a0a18029806726c90a52d",
                    10, "51080ba2c1cf9351dc94dc61ba6f303ae8e2234748b5d4738bc8d6c33f10b860"),
            new LegalV29AcceptanceInventory.CatalogFingerprint(
                    12, "28c4c52db8902f5097d957b7f7ad1263e7398eec719c482816e5ed41e194adb5",
                    125, "1b2af7407adbff4f9236d83dc1f0a93627cfe295647a6dfe6e745da5614a4c1b",
                    100, "cb327581c9af8910b3e94b98d2bb814973c4dc651a248ec9aa9a9e29cfbb2925",
                    43, "f67d6a99f2c90d9b2e31b3b82f0b0a05201dbec2da1d089ccb08f4e5be347235",
                    53, "735bef4f4132e612f1448cadf039dc9ac351c377b30d4cc93b5841e22ae36ca1",
                    5, "7df57cfa66f5f92adc282732fc09a25a1a76407665b20793f7e729fd8712cdbf"),
            List.of(
                    "4473aaa703d609dd08fe96877477331c5dc6607be404a1ea667bfdb7505ecdca",
                    "a81a40dd7bafb960ed4d7b10732f13d998c12845022f549b59484be09d2942fe",
                    "1f87ce70ba546cdf7174c0d4363b57f09c5f7eee5ed2d4dcdc3c50dcfee3d4cd",
                    "8286a4003e05b279f250fed4323e618ed9de3d6bf0b1d42c459095551fe8fff1",
                    "30ea186928151a86bc29f2fe9bfb541794a8a794d77d0070193d5cfdf355e578",
                    "e32a46e7f9ed5434f3cd2b8c3789f659cdffb15576319c7268be6721c75b11be"));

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
                  a.attstorage,a.attcompression,a.attoptions,cn.nspname,co.collname,pg_get_expr(d.adbin,d.adrelid),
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
