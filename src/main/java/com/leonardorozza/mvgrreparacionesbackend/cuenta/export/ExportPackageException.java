package com.leonardorozza.mvgrreparacionesbackend.cuenta.export;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;

/** Sanitized internal failure; never carries SQL, paths, row values or credentials. */
public final class ExportPackageException extends RuntimeException implements FailureCause.Origin {
    public enum Code { ACCESS_DENIED, INCONSISTENT_RELATION, INVALID_EVIDENCE, CAPACITY_EXCEEDED, REPORT_TOO_LARGE, UNAVAILABLE, INVALID_PACKAGE }
    private final Code code;
    private final String origin;
    public ExportPackageException(Code code) { this(code, null); }
    /** Remembers which failure started it, never its text nor the failure itself. */
    public ExportPackageException(Code code, Throwable hidden) {
        super("No se pudo preparar el paquete de datos (" + code.name() + ").");
        this.code = code;
        this.origin = hidden == null ? null : FailureCause.of(hidden);
    }
    public Code code() { return code; }
    @Override public String origin() { return origin; }
}
