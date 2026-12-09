package com.leonardorozza.mvgrreparacionesbackend;

/**
 * Single source of truth for the PostgreSQL image used by every Testcontainers test.
 *
 * <p>It must stay identical to the production server (Railway: {@code PostgreSQL 18.7 (Debian
 * 18.7-1.pgdg13+5)}). Debian rather than Alpine keeps glibc collations, {@code datcollversion} and
 * therefore every recovery/legal catalog fingerprint equal to production. Changing this tag requires
 * recapturing those fingerprints; see DEPLOY.md, section 2.1 ("Política de versión de PostgreSQL").
 */
public final class TestPostgres {
    public static final String IMAGE = "postgres:18.7";

    private TestPostgres() { }
}
