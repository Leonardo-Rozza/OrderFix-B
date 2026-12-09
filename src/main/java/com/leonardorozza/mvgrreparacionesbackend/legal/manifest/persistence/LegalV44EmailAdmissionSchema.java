package com.leonardorozza.mvgrreparacionesbackend.legal.manifest.persistence;

import com.leonardorozza.mvgrreparacionesbackend.legal.manifest.core.LegalManifestIssueCode;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

/** Additive V44 admission metadata. Historical V43 catalog tuples are not redefined. */
final class LegalV44EmailAdmissionSchema {
    static final String FLYWAY_SCRIPT = "V44__email_delivery_guardrails.sql";
    static final int FLYWAY_CHECKSUM = -2131039537; // CRC32 over the exact migration resource, checked by the PG compatibility test.
    private static final String TABLES = "'email_send_daily_budget','email_send_recipient_cooldown'";

    private LegalV44EmailAdmissionSchema() { }

    static void verify(JdbcTemplate jdbc) {
        // The additive tables do not modify any existing paid, legal, closure or photo object.
        LegalV43PaidSubscriptionSchema.verify(jdbc);
        List<Column> actual = jdbc.query("""
                SELECT c.relname,a.attname,format_type(a.atttypid,a.atttypmod),a.attnotnull,a.attnum
                  FROM pg_catalog.pg_attribute a
                  JOIN pg_catalog.pg_class c ON c.oid=a.attrelid
                  JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace
                 WHERE n.nspname='public' AND c.relname IN (%s) AND a.attnum>0
                 ORDER BY c.relname,a.attnum
                """.formatted(TABLES), (rs, row) -> new Column(rs.getString(1), rs.getString(2),
                rs.getString(3), rs.getBoolean(4), rs.getInt(5)));
        if (!actual.equals(List.of(
                new Column("email_send_daily_budget", "utc_day", "date", true, 1),
                new Column("email_send_daily_budget", "attempt_count", "integer", true, 2),
                new Column("email_send_recipient_cooldown", "recipient_digest", "character varying(64)", true, 1),
                new Column("email_send_recipient_cooldown", "last_attempt_at", "timestamp with time zone", true, 2)))) {
            incompatible();
        }
        require(jdbc, """
                SELECT count(*)=2 AND bool_and(c.relkind='r' AND c.relpersistence='p'
                    AND NOT c.relrowsecurity AND NOT c.relforcerowsecurity AND NOT c.relispartition
                    AND c.relreplident='d' AND c.reloptions IS NULL
                    AND c.relowner=(SELECT relowner FROM pg_class WHERE oid='public.flyway_schema_history'::regclass)
                    AND NOT EXISTS(SELECT 1 FROM pg_inherits i WHERE i.inhrelid=c.oid OR i.inhparent=c.oid)
                    AND NOT EXISTS(SELECT 1 FROM pg_policy p WHERE p.polrelid=c.oid)
                    AND NOT EXISTS(SELECT 1 FROM pg_trigger t WHERE t.tgrelid=c.oid)
                    AND NOT EXISTS(SELECT 1 FROM pg_rewrite r WHERE r.ev_class=c.oid)
                    AND NOT EXISTS(SELECT 1 FROM pg_depend d JOIN pg_rewrite r ON r.oid=d.objid
                        WHERE d.classid='pg_rewrite'::regclass AND d.refobjid=c.oid))
                  FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
                 WHERE n.nspname='public' AND c.relname IN (%s)
                """.formatted(TABLES));
        require(jdbc, """
                SELECT count(*)=4 AND bool_and(NOT a.attisdropped AND a.attidentity=''
                    AND a.attgenerated='' AND a.attacl IS NULL AND (SELECT array_agg(opt ORDER BY ord) FROM unnest(a.attoptions) WITH ORDINALITY attopt(opt,ord) /* PG18 pgdg per-column creation stamp, not schema */ WHERE opt !~ '^pg_attver=[0-9]+$') IS NULL
                    AND a.attndims=0 AND a.attislocal AND a.attinhcount=0 AND NOT a.atthasmissing
                    AND a.attmissingval IS NULL AND a.attstorage=t.typstorage AND a.attcompression=''
                    AND a.attstattarget IS NULL /* PG17+ stores the default statistics target as NULL (was -1) */
                    AND a.attcollation=t.typcollation
                    AND NOT EXISTS(SELECT 1 FROM pg_attrdef d WHERE d.adrelid=a.attrelid AND d.adnum=a.attnum))
                  FROM pg_attribute a JOIN pg_class c ON c.oid=a.attrelid
                  JOIN pg_namespace n ON n.oid=c.relnamespace JOIN pg_type t ON t.oid=a.atttypid
                 WHERE n.nspname='public' AND c.relname IN (%s) AND a.attnum>0
                """.formatted(TABLES));
        require(jdbc, """
                SELECT count(*)=16 AND count(DISTINCT (c.oid,a.privilege_type))=16
                    AND bool_and(a.grantee=c.relowner AND a.grantor=c.relowner
                    AND NOT a.is_grantable AND a.privilege_type IN /* PG17+ owner default ACL adds MAINTAIN (arwdDxtm) */
                        ('INSERT','SELECT','UPDATE','DELETE','TRUNCATE','REFERENCES','TRIGGER','MAINTAIN'))
                  FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
                  CROSS JOIN LATERAL aclexplode(COALESCE(c.relacl,acldefault('r',c.relowner))) a
                 WHERE n.nspname='public' AND c.relname IN (%s)
                """.formatted(TABLES));
        List<Constraint> constraints = jdbc.query("""
                SELECT c.relname,k.conname,pg_get_constraintdef(k.oid,true),
                    k.convalidated AND NOT k.condeferrable AND NOT k.condeferred
                    AND k.conislocal AND k.coninhcount=0 AND k.conparentid=0
                  FROM pg_constraint k JOIN pg_class c ON c.oid=k.conrelid
                 WHERE k.conrelid IN (SELECT c.oid FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
                           WHERE n.nspname='public' AND c.relname IN (%s))
                    OR k.confrelid IN (SELECT c.oid FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
                           WHERE n.nspname='public' AND c.relname IN (%s))
                 ORDER BY c.relname,k.conname
                """.formatted(TABLES, TABLES), (rs, row) -> new Constraint(rs.getString(1), rs.getString(2),
                rs.getString(3), rs.getBoolean(4)));
        // PostgreSQL 18.7 stores NOT NULL as named contype 'n' rows; they are real catalog evidence, listed in full.
        if (!constraints.equals(List.of(
                new Constraint("email_send_daily_budget", "ck_email_send_daily_budget_attempt_count",
                        "CHECK (attempt_count >= 0)", true),
                new Constraint("email_send_daily_budget", "email_send_daily_budget_attempt_count_not_null",
                        "NOT NULL attempt_count", true),
                new Constraint("email_send_daily_budget", "email_send_daily_budget_utc_day_not_null",
                        "NOT NULL utc_day", true),
                new Constraint("email_send_daily_budget", "pk_email_send_daily_budget", "PRIMARY KEY (utc_day)", true),
                new Constraint("email_send_recipient_cooldown", "ck_email_send_recipient_digest",
                        "CHECK (recipient_digest::text ~ '^[0-9a-f]{64}$'::text)", true),
                new Constraint("email_send_recipient_cooldown", "email_send_recipient_cooldown_last_attempt_at_not_null",
                        "NOT NULL last_attempt_at", true),
                new Constraint("email_send_recipient_cooldown", "email_send_recipient_cooldown_recipient_digest_not_null",
                        "NOT NULL recipient_digest", true),
                new Constraint("email_send_recipient_cooldown", "pk_email_send_recipient_cooldown",
                        "PRIMARY KEY (recipient_digest)", true)))) {
            incompatible();
        }
        List<String> indexes = jdbc.queryForList("""
                SELECT pg_get_indexdef(i.indexrelid)
                  FROM pg_index i JOIN pg_class c ON c.oid=i.indrelid
                  JOIN pg_namespace n ON n.oid=c.relnamespace
                 WHERE n.nspname='public' AND c.relname IN (%s)
                 ORDER BY c.relname
                """.formatted(TABLES), String.class);
        if (!indexes.equals(List.of(
                "CREATE UNIQUE INDEX pk_email_send_daily_budget ON public.email_send_daily_budget USING btree (utc_day)",
                "CREATE UNIQUE INDEX pk_email_send_recipient_cooldown ON public.email_send_recipient_cooldown USING btree (recipient_digest)"))) {
            incompatible();
        }
        require(jdbc, """
                SELECT count(*)=2 AND bool_and(i.indisunique AND i.indisprimary AND NOT i.indisexclusion
                    AND NOT i.indnullsnotdistinct AND i.indimmediate AND NOT i.indisclustered
                    AND i.indisvalid AND NOT i.indcheckxmin AND i.indisready AND i.indislive
                    AND NOT i.indisreplident AND i.indnatts=1 AND i.indnkeyatts=1
                    AND i.indexprs IS NULL AND i.indpred IS NULL AND idx.relkind='i'
                    AND idx.relpersistence='p' AND idx.reloptions IS NULL AND idx.relowner=c.relowner)
                  FROM pg_index i JOIN pg_class c ON c.oid=i.indrelid
                  JOIN pg_class idx ON idx.oid=i.indexrelid JOIN pg_namespace n ON n.oid=c.relnamespace
                 WHERE n.nspname='public' AND c.relname IN (%s)
                """.formatted(TABLES));
    }

    static void verifyAbsent(JdbcTemplate jdbc, String schema) {
        Boolean present = jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
                    WHERE n.nspname=? AND c.relname IN
                        ('email_send_daily_budget','email_send_recipient_cooldown',
                         'pk_email_send_daily_budget','pk_email_send_recipient_cooldown'))
                """, Boolean.class, schema);
        if (!Boolean.FALSE.equals(present)) incompatible();
    }

    private static void require(JdbcTemplate jdbc, String sql) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject(sql, Boolean.class))) incompatible();
    }

    private static void incompatible() {
        throw new LegalEditorialOperationalException(LegalManifestIssueCode.SCHEMA_DRIFT, "database/schema");
    }

    private record Column(String table, String name, String type, boolean required, int position) { }
    private record Constraint(String table, String name, String definition, boolean canonical) { }
}
