package com.leonardorozza.mvgrreparacionesbackend.photos;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.MomentoFoto;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class PrivatePhotoDtos {
    private PrivatePhotoDtos() { }
    /** Statement the actor confirms before a photo may be registered; shown by the client and stored as a timestamp. */
    public static final String ATTESTATION_TEXT = "Confirmo que el cliente autorizó registrar fotos de su equipo.";
    public record Limits(int maxBytes, List<String> mimeTypes, int maxFotos) {
        public Limits { mimeTypes = List.copyOf(mimeTypes); }
    }
    public record Requirements(String atestacionTexto, Limits limites) { }
    public record Attestation(boolean confirmada) { }
    public record Create(String nombre, String mimeType, long bytes, String sha256, MomentoFoto momento, Attestation atestacion) {
        @Override public String toString() { return "PhotoCreate[redacted]"; }
    }
    public record Upload(String method, String url) { }
    public record Intention(UUID id, String estado, Instant expiresAt, Upload upload) { }
    public record Photo(UUID id, MomentoFoto momento, String mimeType, long bytes, String sha256, Instant createdAt) { }
    public record Result<T>(T value, boolean reused) { }
    public record Content(String mimeType, byte[] bytes) {
        @Override public String toString() { return "PhotoContent[redacted]"; }
    }
}
