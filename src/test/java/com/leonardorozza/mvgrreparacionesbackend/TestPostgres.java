package com.leonardorozza.mvgrreparacionesbackend;

/** Single source of truth for the PostgreSQL image used by every Testcontainers test. */
public final class TestPostgres {
    public static final String IMAGE = "postgres:16.14-alpine";

    private TestPostgres() { }
}
