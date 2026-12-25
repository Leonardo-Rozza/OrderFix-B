package com.leonardorozza.mvgrreparacionesbackend.photos;

import com.leonardorozza.mvgrreparacionesbackend.observability.HiddenFailure;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import static com.leonardorozza.mvgrreparacionesbackend.photos.PrivatePhotoDtos.*;

@RestController
@RequestMapping("/api/reparaciones/{repair}")
@PreAuthorize("hasAnyRole('ADMIN','USER')")
public class PrivatePhotoController {
    /** Megabytes that photos may take in memory at once, for the whole application; the rest wait for room. */
    static final int ROOM=64;
    private static final int LARGEST=megabytes(PrivatePhotoImageValidator.MAX_BYTES);
    private final Semaphore room=new Semaphore(ROOM,true);
    Duration patience=Duration.ofSeconds(20);
    private final ObjectProvider<PrivatePhotoService> services;
    public PrivatePhotoController(ObjectProvider<PrivatePhotoService> services) { this.services=services; }
    private PrivatePhotoService service() {
        var result=services.getIfAvailable(); if(result==null) throw PrivatePhotoException.unavailable(); return result;
    }
    @GetMapping("/requisitos-fotos")
    public ResponseEntity<Requirements> requirements(@AuthenticationPrincipal AuthenticatedUserPrincipal actor,@PathVariable long repair) {
        return response(HttpStatus.OK,service().requirements(actor,repair));
    }
    @PostMapping("/cargas-foto")
    public ResponseEntity<Intention> create(@AuthenticationPrincipal AuthenticatedUserPrincipal actor,@PathVariable long repair,
            @RequestHeader(name="Idempotency-Key",required=false) String key,@RequestBody Create input) {
        Result<Intention> result=service().create(actor,repair,key,input);
        return response(result.reused()?HttpStatus.OK:HttpStatus.CREATED,result.value());
    }
    @GetMapping("/cargas-foto/{id}")
    public ResponseEntity<Intention> intention(@AuthenticationPrincipal AuthenticatedUserPrincipal actor,@PathVariable long repair,@PathVariable UUID id) {
        return response(HttpStatus.OK,service().intention(actor,repair,id));
    }
    @PutMapping("/cargas-foto/{id}/contenido")
    public ResponseEntity<Intention> upload(@AuthenticationPrincipal AuthenticatedUserPrincipal actor,@PathVariable long repair,
            @PathVariable UUID id,HttpServletRequest request) throws IOException {
        var service=service();
        // Authenticate persisted actor/tenant before consuming a potentially large body.
        service.intention(actor,repair,id);
        long declared=request.getContentLengthLong();
        if(declared>PrivatePhotoImageValidator.MAX_BYTES) throw PrivatePhotoException.invalid();
        // Twice: what arrived, plus the copy being sent or read back from the storage.
        int taken=2*(declared<0?LARGEST:megabytes(declared));
        takeRoom(taken);
        try {
            byte[] bytes=request.getInputStream().readNBytes(PrivatePhotoImageValidator.MAX_BYTES+1);
            return response(HttpStatus.OK,service.upload(actor,repair,id,request.getContentType(),bytes));
        } finally { room.release(taken); }
    }
    @PostMapping("/cargas-foto/{id}/finalizaciones")
    public ResponseEntity<Photo> finish(@AuthenticationPrincipal AuthenticatedUserPrincipal actor,@PathVariable long repair,
            @PathVariable UUID id,HttpServletRequest request) throws IOException {
        if(request.getInputStream().read()!=-1) throw PrivatePhotoException.invalid();
        var service=service();
        takeRoom(LARGEST);
        try {
            var result=service.finish(actor,repair,id);
            return response(result.reused()?HttpStatus.OK:HttpStatus.CREATED,result.value());
        } finally { room.release(LARGEST); }
    }
    @GetMapping("/fotos")
    public ResponseEntity<java.util.List<Photo>> photos(@AuthenticationPrincipal AuthenticatedUserPrincipal actor,@PathVariable long repair) {
        return response(HttpStatus.OK,service().photos(actor,repair));
    }
    @GetMapping("/fotos/{id}/contenido")
    public void content(@AuthenticationPrincipal AuthenticatedUserPrincipal actor,@PathVariable long repair,@PathVariable UUID id,
            HttpServletResponse response) throws IOException {
        var service=service();
        int taken=LARGEST;
        takeRoom(taken);
        try {
            var content=service.content(actor,repair,id);
            // A slow phone only keeps the size of its own photo while it downloads.
            int needed=megabytes(content.bytes().length);
            room.release(taken-needed);
            taken=needed;
            response.setHeader(HttpHeaders.CACHE_CONTROL,CacheControl.noStore().getHeaderValue());
            response.setHeader("X-Content-Type-Options","nosniff");
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION,"inline; filename=photo");
            response.setContentType(content.mimeType());
            response.setContentLength(content.bytes().length);
            // Written here and not by the framework: the bytes stay in memory until the last one leaves.
            response.getOutputStream().write(content.bytes());
        } finally { room.release(taken); }
    }
    @DeleteMapping("/fotos/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthenticatedUserPrincipal actor,@PathVariable long repair,@PathVariable UUID id) {
        service().delete(actor,repair,id); return response(HttpStatus.NO_CONTENT,null);
    }
    private static int megabytes(long bytes) { return (int)Math.max(1,(bytes+999_999)/1_000_000); }
    private void takeRoom(int megabytes) {
        try {
            if(!room.tryAcquire(megabytes,patience.toMillis(),TimeUnit.MILLISECONDS)) throw PrivatePhotoException.unavailable();
        } catch(InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw PrivatePhotoException.unavailable();
        }
    }
    private static <T>ResponseEntity<T> response(HttpStatus status,T body) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(body);
    }
    @ExceptionHandler(PrivatePhotoException.class)
    public ResponseEntity<Map<String,Object>> failure(PrivatePhotoException failure) {
        if(failure.status().is5xxServerError()) HiddenFailure.note("Fotos",failure);
        var builder=ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON);
        if(failure.code().equals("OPERACION_EN_PROGRESO")) builder.header("Retry-After","1");
        return builder.body(Map.of("status",failure.status().value(),"error",failure.status().getReasonPhrase(),
                "code",failure.code(),"message",failure.getMessage(),"details",failure.details()));
    }
    @ExceptionHandler({org.springframework.http.converter.HttpMessageNotReadableException.class,
        org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Map<String,Object>> invalid(Exception ignored) { return failure(PrivatePhotoException.invalid()); }
}
