package com.leonardorozza.mvgrreparacionesbackend.photos;

import org.springframework.http.HttpStatus;
import java.util.Map;

public final class PrivatePhotoException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final Map<String,Object> details;
    private final boolean fileMissing;
    private PrivatePhotoException(HttpStatus status, String code, String message, Map<String,Object> details, boolean fileMissing) {
        super(message);
        this.status=status; this.code=code; this.details=Map.copyOf(details); this.fileMissing=fileMissing;
    }
    public HttpStatus status() { return status; }
    public String code() { return code; }
    public Map<String,Object> details() { return details; }
    public static PrivatePhotoException invalid() { return of(HttpStatus.BAD_REQUEST,"FOTO_INVALIDA"); }
    public static PrivatePhotoException unavailable() { return of(HttpStatus.SERVICE_UNAVAILABLE,"FOTOS_PRIVADAS_NO_DISPONIBLES"); }
    /** The storage answered that the file of an associated photo does not exist; never set for an outage. */
    public boolean isFileMissing() { return fileMissing; }
    /** Same answer as {@link #unavailable()} for the person; only the backup tells them apart. */
    public static PrivatePhotoException fileMissing() {
        var same=unavailable(); return new PrivatePhotoException(same.status,same.code,same.getMessage(),Map.of(),true);
    }
    public static PrivatePhotoException missing() { return of(HttpStatus.NOT_FOUND,"FOTO_NO_ENCONTRADA"); }
    public static PrivatePhotoException forbidden() { return of(HttpStatus.FORBIDDEN,"FOTO_ACTOR_NO_PERMITIDO"); }
    public static PrivatePhotoException expired() { return of(HttpStatus.CONFLICT,"INTENCION_FOTO_EXPIRADA"); }
    public static PrivatePhotoException required() { return of(HttpStatus.UNPROCESSABLE_ENTITY,"ATESTACION_REQUERIDA"); }
    public static PrivatePhotoException of(HttpStatus status, String code) { return new PrivatePhotoException(status,code,"No se pudo completar la operación de fotos.",Map.of(),false); }
    /** The order is closed: its photos are frozen along with the rest of the order. */
    public static PrivatePhotoException closed(String message) { return new PrivatePhotoException(HttpStatus.CONFLICT,"REPARACION_CERRADA",message,Map.of(),false); }
}
