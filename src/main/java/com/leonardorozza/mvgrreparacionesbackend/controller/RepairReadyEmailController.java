package com.leonardorozza.mvgrreparacionesbackend.controller;

import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.reparacion.RepairReadyEmailStatusDTO;
import com.leonardorozza.mvgrreparacionesbackend.service.notification.RepairReadyEmailStatusService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/** Authenticated status/requeue only. This controller never sends mail or accepts a recipient. */
@RestController
@RequestMapping("/api/reparaciones/{id}/notificacion-email")
@PreAuthorize("hasAnyRole('ADMIN','USER')")
public class RepairReadyEmailController {
    private final RepairReadyEmailStatusService service;

    public RepairReadyEmailController(RepairReadyEmailStatusService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<RepairReadyEmailStatusDTO> status(@PathVariable Long id) {
        return response(service.getStatus(id));
    }

    @PostMapping("/reintentos")
    public ResponseEntity<RepairReadyEmailStatusDTO> retry(@PathVariable Long id, HttpServletRequest request)
            throws IOException {
        // Read actual bytes, including unknown-length/chunked requests; Content-Length is not an authority.
        if (request.getQueryString() != null || request.getInputStream().read() != -1) {
            throw new BadRequestException("REPAIR_EMAIL_RETRY_INVALID", "Retry requires an empty body and no query parameters.");
        }
        return response(service.retry(id));
    }

    private static ResponseEntity<RepairReadyEmailStatusDTO> response(RepairReadyEmailStatusDTO value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate())
                .header("X-Content-Type-Options", "nosniff").body(value);
    }
}
