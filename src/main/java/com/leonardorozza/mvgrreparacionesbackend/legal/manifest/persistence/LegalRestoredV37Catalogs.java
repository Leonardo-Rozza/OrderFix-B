package com.leonardorozza.mvgrreparacionesbackend.legal.manifest.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import com.leonardorozza.mvgrreparacionesbackend.legal.manifest.core.LegalManifestIssueCode;

import java.util.List;

/**
 * Exact public/V37 catalogs rebuilt by PostgreSQL 18.7 pg_dump/pg_restore.
 * Original migration fingerprints stay frozen. No SQL normalization, learned baseline,
 * privilege bypass or recovery/reopening authorization is provided by these alternatives.
 */
final class LegalRestoredV37Catalogs {
    // Independently captured by LegalV37RestoreSchemaSnapshot and exercised by real restore ITs.
    static final LegalV27ImportInventory.CatalogFingerprint IMPORT = new LegalV27ImportInventory.CatalogFingerprint(
            12, "d3b0a50cb6cbdf0a0a8eab97bd10ae0e1f8e605ce009c6083ae77e1827257ad9",
            93, "71ce2628bcac127f8798bbd5098563c8bd3a43c8fc505bd7794dfaa726ae96a7",
            180, "12c52834681d065c5573a47998a8d9193ee4e3fa20b30f4f5bbc11cd1de634e9",
            29, "abeac5efc129a5703ad4a2a82d83683c04baeec57b1252314e412813749474c9",
            6, "308609421640e4120de7cf8621a605b541287c0808e9b44ca0f64f782df2874e");
    static final LegalV27EditorialInventory.CatalogFingerprint EDITORIAL = new LegalV27EditorialInventory.CatalogFingerprint(
            19, "75d5f6e901a16eee4c17b0f3cde6f1306870ff60d01f2d07960e9dbb74b53c91",
            130, "96f80a77a192335c8a3dc5b8c37ad493426502a98d401c83b13059de853ce705",
            246, "ca1b9d934733ebf7757cbc59053b5b56506469dc9be5f244edf0d5d783ea3826",
            58, "6d966b87423b214ef58c1976009cef8b5b99234664ee374aa5aec3cf54b47a36",
            10, "51080ba2c1cf9351dc94dc61ba6f303ae8e2234748b5d4738bc8d6c33f10b860");
    static final LegalV29AcceptanceInventory.CatalogFingerprint ACCEPTANCE = new LegalV29AcceptanceInventory.CatalogFingerprint(
            12, "28c4c52db8902f5097d957b7f7ad1263e7398eec719c482816e5ed41e194adb5",
            125, "1b2af7407adbff4f9236d83dc1f0a93627cfe295647a6dfe6e745da5614a4c1b",
            206, "de635e73d058ac4658461a5b5078e3578272283a6e5779e9fe3db4a349a251e6",
            43, "f67d6a99f2c90d9b2e31b3b82f0b0a05201dbec2da1d089ccb08f4e5be347235",
            49, "76d982d5b3c6260d065d67c6ae52c4810fc69a017f9671b892b488699cef9e61",
            5, "7df57cfa66f5f92adc282732fc09a25a1a76407665b20793f7e729fd8712cdbf");

    // A whole tuple is accepted, never an independent migrated/restored choice for each delta.
    static final List<String> CLOSURE_DELTAS = List.of(
            "497e46b8e3f244c51f4dce7adae56ff34608d6f677c1eec2c43d5a522b4b8cb1",
            "da15e442f7b0b62bf2ecfa58646fb101c959df0dec8a2195376935007225222c",
            "ffbefd70727d2a53d6b06a80f6083751784de22354aa76e10d6a9a86755290db",
            "6c17e904bd3f8df07e7f614ac7562aee433eafd8e03392ea6318f243f46a5333");
    static final String PHOTO = "07d3255f1d255c85af4170c3581def6d40dd3137a2bf92360b22784c5abe2e5e";

    private LegalRestoredV37Catalogs() { }

    /** History-only dispatch; deliberately does not call verify() or recurse into the V27 bases. */
    static boolean hasExactV37History(JdbcTemplate jdbc, String schema) {
        if (!"public".equals(schema)) return false;
        try {
            return new LegalV29AcceptanceSchemaVerifier(jdbc, schema).workshopClosureSchemaVersion() == 37;
        } catch (LegalEditorialOperationalException failure) {
            // Each historical caller retains its own schema-error contract (including import/dry-run).
            if (failure.issue().code() == LegalManifestIssueCode.SCHEMA_DRIFT) return false;
            throw failure;
        }
    }
}
