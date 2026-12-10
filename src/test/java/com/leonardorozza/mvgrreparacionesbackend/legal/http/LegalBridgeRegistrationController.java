package com.leonardorozza.mvgrreparacionesbackend.legal.http;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.AuthResponseDto;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Test-only registration route that keeps exercising the legal bridge now that the production
 * AuthController registers through RegistroService directly. Removed together with legal/ in Phase 4.
 */
// Never-active profile: component scanning must not map a second /api/auth/register.
@Profile("legal-bridge-controller-test-only")
@RestController
@RequestMapping("/api/auth")
public final class LegalBridgeRegistrationController {
    private final LegalRegistrationHttpBridge bridge;

    public LegalBridgeRegistrationController(LegalRegistrationHttpBridge bridge) { this.bridge = bridge; }

    @PostMapping("/register")
    public ResponseEntity<AuthResponseDto> register(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader(HttpHeaders.ETAG, null);
        return ResponseEntity.status(201).contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CACHE_CONTROL, "no-store").body(bridge.register(request));
    }
}
