package com.leonardorozza.mvgrreparacionesbackend.consent;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/** Wire contracts of the legal consent module. */
public final class ConsentDtos {
    private ConsentDtos() { }

    /** A published legal document with its full markdown text. */
    public record DocumentView(long id, String tipo, String version, String titulo, String sha256,
                               Instant publicadoEn, String contenido) { }

    /** One acceptance of the authenticated user; IP and user agent are evidence, never returned. */
    public record AcceptanceView(long id, long documentoId, String tipo, String version, String titulo,
                                 String sha256, String contexto, Instant aceptadoEn) { }

    public record AcceptRequest(@NotEmpty @Size(max = 10) List<@NotNull @Positive Long> documentos) { }
}
