package com.leonardorozza.mvgrreparacionesbackend.cuenta.recovery;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Maintenance read profile for recovery checkpoints. It never confers write privileges. The schema is
 * accredited by Flyway: every history row succeeded, every migration shipped with this application is
 * applied and the latest applied version is the latest shipped one. No catalog fingerprints, no
 * PostgreSQL minor pin: a supported major (16 or newer) with the pinned session settings is enough.
 */
public final class RecoveryReadSchemaPreflight {
    private static final Pattern MIGRATION = Pattern.compile("V(\\d+)__.+\\.sql");

    private RecoveryReadSchemaPreflight() { }

    public static void require(JdbcTemplate jdbc) {
        checkpointVersion(jdbc);
    }

    /** Validates the session and schema history, then returns the checkpoint format this build writes. */
    public static int checkpointVersion(JdbcTemplate jdbc) {
        try {
            Objects.requireNonNull(jdbc);
            Boolean session = jdbc.queryForObject("""
                    SELECT current_setting('server_version_num')::integer >= 160000
                      AND current_setting('transaction_isolation')='repeatable read'
                      AND current_setting('transaction_read_only')='on'
                      AND replace(current_setting('search_path'),' ','')='pg_catalog,public,pg_temp'
                      AND current_setting('row_security')='off'
                      AND current_setting('TimeZone')='UTC'
                      AND current_setting('DateStyle')='ISO, YMD'
                      AND current_setting('IntervalStyle')='postgres'
                      AND current_setting('bytea_output')='hex'
                      AND current_setting('extra_float_digits')='3'
                    """, Boolean.class);
            if (!Boolean.TRUE.equals(session)) throw new Rejected();
            List<Applied> history = jdbc.query(
                    "SELECT version, success FROM public.flyway_schema_history ORDER BY installed_rank",
                    (row, index) -> new Applied(row.getString("version"), row.getBoolean("success")));
            verifyHistory(applicationVersions(), history);
            return RecoveryCheckpoint.CURRENT_FORMAT;
        } catch (Rejected rejected) {
            throw rejected;
        } catch (RuntimeException failure) {
            throw new Rejected();
        }
    }

    /** One Flyway history row; a null version is a repeatable or marker row, never a versioned migration. */
    record Applied(String version, boolean success) { }

    static void verifyHistory(SortedSet<Integer> shipped, List<Applied> history) {
        if (shipped.isEmpty() || history == null || history.isEmpty()) throw new Rejected();
        var applied = new TreeSet<Integer>();
        for (Applied row : history) {
            if (!row.success()) throw new Rejected();
            if (row.version() == null) continue;
            if (!row.version().matches("\\d{1,9}")) throw new Rejected();
            applied.add(Integer.parseInt(row.version()));
        }
        if (applied.isEmpty() || !applied.last().equals(shipped.last()) || !applied.containsAll(shipped)) {
            throw new Rejected();
        }
    }

    /** Versions of the migrations packaged with this build, from the same location Flyway reads. */
    static SortedSet<Integer> applicationVersions() {
        try {
            var versions = new TreeSet<Integer>();
            for (Resource resource : new PathMatchingResourcePatternResolver()
                    .getResources("classpath*:db/migration/V*__*.sql")) {
                String name = resource.getFilename();
                Matcher matcher = name == null ? null : MIGRATION.matcher(name);
                if (matcher == null || !matcher.matches()) throw new Rejected();
                versions.add(Integer.parseInt(matcher.group(1)));
            }
            return versions;
        } catch (IOException | RuntimeException failure) {
            if (failure instanceof Rejected rejected) throw rejected;
            throw new Rejected();
        }
    }

    public static final class Rejected extends RuntimeException {
        private Rejected() { super("El esquema no admite la lectura segura de recuperación."); }
    }
}
