package com.leonardorozza.mvgrreparacionesbackend.legal.http;

import com.leonardorozza.mvgrreparacionesbackend.config.security.RateLimitProperties;
import com.leonardorozza.mvgrreparacionesbackend.controller.AuthController;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.AuthResponseDto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.RegisterRequestDto;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.AuthService;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.CuentaService;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.RegistroService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;

import static org.mockito.Mockito.mock;

/**
 * Test-only registration route that keeps exercising the legal bridge now that the production
 * controller registers through RegistroService directly. Removed together with legal/ in Phase 4.
 */
public final class LegalBridgeAuthController extends AuthController {
    private final LegalRegistrationHttpBridge bridge;

    public LegalBridgeAuthController(AuthService auth, LegalRegistrationHttpBridge bridge, CuentaService account) {
        super(auth, mock(RegistroService.class), account, new RateLimitProperties());
        this.bridge = bridge;
    }

    @Override
    @PostMapping("/register")
    public ResponseEntity<AuthResponseDto> register(RegisterRequestDto ignored, HttpServletResponse response) {
        throw new UnsupportedOperationException("Use bridgeRegister");
    }

    @PostMapping("/register-bridge")
    public ResponseEntity<AuthResponseDto> bridgeRegister(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader(HttpHeaders.ETAG, null);
        return ResponseEntity.status(201).contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CACHE_CONTROL, "no-store").body(bridge.register(request));
    }
}
